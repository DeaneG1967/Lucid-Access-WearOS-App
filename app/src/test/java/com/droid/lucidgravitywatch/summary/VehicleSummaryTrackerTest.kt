package com.droid.lucidgravitywatch.summary

import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.storage.InMemorySessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cached car summary behind the tile and the complication. */
class VehicleSummaryTrackerTest {

    private class FakeTransport : LucidGrpcTransport {
        var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        var cancelled = false
        var failure: Throwable? = null
        var lockCode = 2 // locked
        var reportMs = 1792113000000L
        var answersWithNoCars = false
        /** Sent instead of the usual answer when set. */
        var reply: ByteArray? = null

        override suspend fun unaryCall(
            region: LucidRegion,
            serviceMethod: String,
            requestProtobuf: ByteArray,
            bearerToken: String?,
            extraHeaders: Map<String, String>
        ): ByteArray {
            calls++
            try {
                gate?.await()
            } catch (err: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw err
            }
            failure?.let { throw it }
            if (answersWithNoCars) return ByteArray(0)
            reply?.let { return it }
            return LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "veh-1",
                vin = "50EA1GBA7RA000001",
                nickname = "Gravity Dream",
                modelCode = 2,
                powerCode = 2,
                lockCode = lockCode,
                lastUpdatedMs = reportMs
            )
        }
    }

    private class CountingStore : VehicleSummaryStore {
        var saves = 0
        private var summary: VehicleSummary? = null
        override fun load(): VehicleSummary? = summary
        override fun save(summary: VehicleSummary) {
            saves++
            this.summary = summary
        }

        override fun clear() {
            summary = null
        }

        private var expiredSignIn: String? = null
        override fun loadExpiredSignIn(): String? = expiredSignIn
        override fun saveExpiredSignIn(mark: String?) {
            expiredSignIn = mark
        }
    }

    private var now = 1_000_000L
    private var updateRequests = 0
    private val store = CountingStore()
    private val tracker = VehicleSummaryTracker(store, nowMs = { now }, requestSurfaceUpdate = { updateRequests++ })
    private val transport = FakeTransport()
    private val sessionStore = InMemorySessionStore()
    private var elapsed = 0L
    private val repository = LucidCloudVehicleRepository(
        transport = transport,
        sessionStore = sessionStore,
        vehicleStateObserver = tracker,
        elapsedRealtimeMs = { elapsed }
    )

    private fun signIn(refreshToken: String = "refresh-token") {
        sessionStore.saveSession(
            LucidSession(
                uid = "user-01",
                idToken = "id-token",
                refreshToken = refreshToken,
                gigyaJwt = "gigya",
                expiryTimeSec = ((System.currentTimeMillis() / 1000L) + 3600L).toInt(),
                userEmail = "driver@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                region = LucidRegion.US
            )
        )
    }

    @Test
    fun concurrentDrawsShareOneRequestAndOnlyLastCancellationAbortsIt() = runTest {
        signIn()
        sessionStore.setSelectedVehicleId("veh-1")
        val gate = CompletableDeferred<Unit>()
        transport.gate = gate
        val tile = async { tracker.currentOrRefreshed(repository) }
        val watch = async { tracker.currentOrRefreshed(repository) }
        yield()
        yield()
        assertEquals(1, transport.calls)
        tile.cancelAndJoin()
        assertFalse(transport.cancelled)
        gate.complete(Unit)
        assertEquals("veh-1", watch.await()?.vehicleId)
        assertEquals(1, transport.calls)
        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        transport.gate = CompletableDeferred()
        val alone = async { tracker.currentOrRefreshed(repository) }
        yield()
        yield()
        alone.cancelAndJoin()
        yield()
        assertTrue(transport.cancelled)
        assertEquals(2, transport.calls)
    }

    @Test
    fun timeoutBacksOffAndKeepsSelectedSummary() = runTest {
        signIn()
        repository.fetchVehicles()
        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        transport.gate = CompletableDeferred()
        repeat(3) { assertEquals("veh-1", tracker.currentOrRefreshed(repository)?.vehicleId) }
        assertEquals(2, transport.calls)
        now += VehicleSummaryTracker.RETRY_DELAY_MS
        transport.gate = null
        tracker.currentOrRefreshed(repository)
        assertEquals(3, transport.calls)
    }

    @Test
    fun changingSelectionClearsOldReadingEvenOfflineAndAfterRestart() = runTest {
        signIn()
        repository.fetchVehicles()
        val old = tracker.current()!!
        repository.setSelectedVehicleId("veh-2")
        assertNull(tracker.current())
        assertNull(store.load())
        assertEquals(2, updateRequests)
        transport.failure = LucidApiException(14, "offline")
        store.save(old) // Simulate interrupted persistence across the two preference files.
        val restarted = VehicleSummaryTracker(store, nowMs = { now })
        assertNull(restarted.currentOrRefreshed(repository))
        sessionStore.setSelectedVehicleId(null)
        assertNull(restarted.currentOrRefreshed(repository))
    }

    @Test
    fun fetchedCarState_isSummarisedAndStored_andSurfacesAreAskedToRedraw() = runTest {
        signIn()

        repository.fetchVehicles()

        val summary = tracker.current()
        assertNotNull(summary)
        assertEquals("veh-1", summary!!.vehicleId)
        assertEquals("Gravity Dream", summary.nickname)
        assertEquals(LockState.LOCKED, summary.lockState)
        assertEquals(now, summary.updatedAtMs)
        assertEquals(summary, store.load())
        assertEquals(1, updateRequests)
    }

    @Test
    fun unchangedCarState_isNotWrittenOrRedrawnOnEveryPoll() = runTest {
        signIn()
        repository.fetchVehicles()

        // The app polls every few seconds; nothing visible changes.
        repeat(10) {
            now += 3_000L
            repository.fetchVehicles()
        }
        assertEquals(1, store.saves)
        assertEquals(1, updateRequests)

        // Once a minute the stored time is brought up to date, without a redraw.
        val originalReport = tracker.current()!!.reportedAtMs
        now += VehicleSummaryTracker.RESAVE_INTERVAL_MS
        repository.fetchVehicles()
        assertEquals(2, store.saves)
        assertEquals(1, updateRequests)
        assertEquals(now, tracker.current()?.updatedAtMs)
        assertEquals(originalReport, tracker.current()?.reportedAtMs)

        // A visible change is stored and redrawn at once.
        now += 3_000L
        transport.lockCode = 1 // unlocked
        repository.fetchVehicles()
        assertEquals(3, store.saves)
        assertEquals(2, updateRequests)
        assertEquals(LockState.UNLOCKED, tracker.current()?.lockState)
    }

    @Test
    fun signOut_removesTheSummary() = runTest {
        signIn()
        repository.fetchVehicles()

        repository.logout()

        assertNull(tracker.current())
        assertNull(store.load())
        assertEquals(2, updateRequests)
        // Nothing to show to someone who is signed out, even if asked.
        assertNull(tracker.currentOrRefreshed(repository))
    }

    @Test
    fun drawingWithAFreshSummary_doesNotContactLucid() = runTest {
        signIn()
        repository.fetchVehicles()
        val callsBefore = transport.calls

        now += VehicleSummaryTracker.REFRESH_AFTER_MS - 1
        val summary = tracker.currentOrRefreshed(repository)

        assertNotNull(summary)
        assertEquals(callsBefore, transport.calls)
    }

    @Test
    fun drawingWithAnOldSummary_refreshesItFirst() = runTest {
        signIn()
        repository.fetchVehicles()
        val callsBefore = transport.calls

        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        transport.lockCode = 1
        val summary = tracker.currentOrRefreshed(repository)

        assertEquals(callsBefore + 1, transport.calls)
        assertEquals(LockState.UNLOCKED, summary?.lockState)
        assertEquals(now, summary?.updatedAtMs)
    }

    @Test
    fun drawingWithNoSummaryYet_fetchesOne() = runTest {
        signIn()

        val summary = tracker.currentOrRefreshed(repository)

        assertEquals(1, transport.calls)
        assertEquals("veh-1", summary?.vehicleId)
    }

    @Test
    fun failedRefresh_keepsTheOldSummary() = runTest {
        signIn()
        repository.fetchVehicles()
        val stored = tracker.current()

        now += VehicleSummaryTracker.REFRESH_AFTER_MS * 3
        transport.failure = LucidApiException(14, "unavailable")
        val summary = tracker.currentOrRefreshed(repository)

        assertEquals(stored, summary)
    }

    /**
     * The token refresh runs on the repository's own scope, by default on an IO thread. A draw
     * waits for its answer for a few seconds of this test's virtual time, which pass at once
     * while a real thread works: run it inline instead, so that the draw sees the refusal.
     */
    private fun repositoryRefreshingInline() = LucidCloudVehicleRepository(
        transport = transport,
        sessionStore = sessionStore,
        vehicleStateObserver = tracker,
        ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
        elapsedRealtimeMs = { elapsed }
    )

    @Test
    fun signInRefusedForGood_isNotTriedAgainOnEveryDraw_untilTheWearerSignsInAgain() = runTest {
        signIn()
        val repository = repositoryRefreshingInline()
        repository.fetchVehicles()
        val stored = tracker.current()
        val callsBefore = transport.calls

        // Lucid rejects the session, and the token refresh too: the sign-in is over.
        now += VehicleSummaryTracker.REFRESH_AFTER_MS * 3
        transport.failure = LucidApiException(16, "unauthenticated")
        assertEquals(stored, tracker.currentOrRefreshed(repository))
        assertEquals(callsBefore + 2, transport.calls)

        // Draw after draw, for hours, and in a new process each time: nothing more is asked.
        // It used to be the same two requests on every draw until the app was opened.
        repeat(8) {
            now += VehicleSummaryTracker.MAX_REFRESH_AFTER_MS
            assertEquals(stored, tracker.currentOrRefreshed(repository))
            val newProcess = VehicleSummaryTracker(store, nowMs = { now })
            assertEquals(stored, newProcess.currentOrRefreshed(repository))
        }
        assertEquals(callsBefore + 2, transport.calls)
        // The watch is still signed in: signing out is the app's to do, where the wearer sees why.
        assertNotNull(repository.getActiveSession())

        // A new sign-in is asked about again.
        transport.failure = null
        signIn(refreshToken = "refresh-token-of-the-new-sign-in")
        now += VehicleSummaryTracker.MAX_REFRESH_AFTER_MS
        val summary = tracker.currentOrRefreshed(repository)
        assertEquals(callsBefore + 3, transport.calls)
        assertEquals(now, summary?.updatedAtMs)
    }

    @Test
    fun signInThatWasRefused_isAskedAboutAgain_onceACarStateGetsThroughWithIt() = runTest {
        signIn()
        val repository = repositoryRefreshingInline()
        repository.fetchVehicles()
        now += VehicleSummaryTracker.REFRESH_AFTER_MS * 3
        transport.failure = LucidApiException(16, "unauthenticated")
        tracker.currentOrRefreshed(repository)
        val refused = transport.calls

        // The refusal was Lucid's mistake, or passed: the app, opened later, reads the car.
        transport.failure = null
        repository.fetchVehicles()
        assertEquals(refused + 1, transport.calls)

        now += VehicleSummaryTracker.MAX_REFRESH_AFTER_MS
        tracker.currentOrRefreshed(repository)
        assertEquals(refused + 2, transport.calls)
    }

    @Test
    fun refreshThatFailsForAnotherReason_isTriedAgain_asBefore() = runTest {
        signIn()
        repository.fetchVehicles()
        now += VehicleSummaryTracker.REFRESH_AFTER_MS * 3
        transport.failure = LucidApiException(14, "unavailable")
        tracker.currentOrRefreshed(repository)
        val failed = transport.calls

        now += VehicleSummaryTracker.RETRY_DELAY_MS
        tracker.currentOrRefreshed(repository)
        assertEquals(failed + 1, transport.calls)
    }

    @Test
    fun onlyVisibleDifferences_countAsAChange() {
        val summary = VehicleSummary(
            vehicleId = "veh-1",
            nickname = "Gravity Dream",
            batteryPercent = 78,
            rangeKm = 540.4,
            lockState = LockState.UNLOCKED,
            isCharging = true,
            isPluggedIn = true,
            updatedAtMs = 1_792_113_000_000L
        )

        assertFalse(summary.differsVisiblyFrom(summary.copy(updatedAtMs = 5L, rangeKm = 540.1)))
        assertTrue(summary.differsVisiblyFrom(summary.copy(batteryPercent = 77)))
        assertTrue(summary.differsVisiblyFrom(summary.copy(rangeKm = 541.4)))
        assertTrue(summary.differsVisiblyFrom(summary.copy(lockState = LockState.LOCKED)))
        assertTrue(summary.differsVisiblyFrom(summary.copy(isCharging = false)))
        assertTrue(summary.differsVisiblyFrom(null))
    }


    @Test
    fun reportTimeThatGoesBack_isRefusedBriefly_thenTaken_soNothingFreezes() = runTest {
        signIn()
        transport.reportMs = 2_000_000L
        repository.fetchVehicles()
        assertEquals(2_000_000L, tracker.current()?.reportedAtMs)

        // An older report right after a newer one: a late answer from a lagging server. Dropped.
        transport.reportMs = 1_000_000L
        transport.lockCode = 1 // unlocked
        try {
            repository.fetchVehicles()
            org.junit.Assert.fail("expected the older report to be dropped")
        } catch (_: com.droid.lucidgravitywatch.repository.SupersededRead) {
        }
        assertEquals(LockState.LOCKED, tracker.current()?.lockState)

        // Half a minute later the car still reports the older time: its clock was set back.
        // The app and the tile take it, instead of showing the old state for good.
        elapsed += LucidCloudVehicleRepository.OLDER_REPORT_GRACE_MS
        assertEquals(1_000_000L, repository.fetchVehicles().single().lastUpdatedMs)
        assertEquals(1_000_000L, tracker.current()?.reportedAtMs)
        assertEquals(LockState.UNLOCKED, tracker.current()?.lockState)

        // From there on reports are taken at once again.
        transport.reportMs = 1_000_500L
        transport.lockCode = 2
        repository.fetchVehicles()
        assertEquals(1_000_500L, tracker.current()?.reportedAtMs)
        assertEquals(LockState.LOCKED, tracker.current()?.lockState)
    }

    @Test
    fun listWithNoCars_doesNotForgetTheChosenCarOrItsReading() = runTest {
        signIn()
        repository.fetchVehicles()
        assertEquals("veh-1", sessionStore.getSelectedVehicleId())

        transport.answersWithNoCars = true
        assertTrue(repository.fetchVehicles().isEmpty())

        assertEquals("veh-1", sessionStore.getSelectedVehicleId())
        assertNotNull(tracker.current())
        assertNotNull(store.load())
    }

    @Test
    fun unchangedNumbersAfterWake_restoreNormalCadenceAcrossRestart() = runTest {
        signIn()
        val hour = 3_600_000L
        now = 100 * hour
        transport.reportMs = now - 8 * hour
        repository.fetchVehicles()
        now += 3_000L
        transport.reportMs = now
        repository.fetchVehicles()
        assertEquals(2, updateRequests)
        assertEquals(now, store.load()?.reportedAtMs)
        val restarted = VehicleSummaryTracker(store, nowMs = { now })
        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        restarted.currentOrRefreshed(repository)
        assertEquals(3, transport.calls)
    }

    @Test
    fun emptyDrawRepliesKeepTheLastReadingAndRespectRetryDelay() = runTest {
        signIn()
        repository.fetchVehicles()
        val original = tracker.current()
        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        transport.answersWithNoCars = true
        repeat(4) { assertEquals(original, tracker.currentOrRefreshed(repository)) }
        assertEquals(2, transport.calls)
        now += VehicleSummaryTracker.RETRY_DELAY_MS
        transport.answersWithNoCars = false
        assertEquals(now, tracker.currentOrRefreshed(repository)?.updatedAtMs)
        assertEquals(3, transport.calls)
    }

    @Test
    fun movingWatchClockBackDoesNotFetchOnEveryDraw() = runTest {
        signIn()
        repository.fetchVehicles()
        now -= 120_000L
        repeat(3) { assertEquals(now, tracker.currentOrRefreshed(repository)?.updatedAtMs) }
        assertEquals(2, transport.calls)
    }

    @Test
    fun carSilentForHours_isAskedAboutLessOften_andAReportingCarEveryTenMinutes() = runTest {
        signIn()
        val hour = 3_600_000L
        now = 100 * hour
        transport.reportMs = now - 8 * hour // parked and asleep since the morning
        repository.fetchVehicles()
        val calls = transport.calls

        // The tile and the complication are each redrawn every half hour, at different times.
        // Nothing about a sleeping car changes that fast, and each request starts the app and
        // the radio from cold: a draw 20 minutes after the last check does not ask again.
        now += 20 * 60_000L
        tracker.currentOrRefreshed(repository)
        assertEquals(calls, transport.calls)

        // Half an hour after the last check it does ask: no reading outlives the next draw.
        now += 10 * 60_000L + 1
        tracker.currentOrRefreshed(repository)
        assertEquals(calls + 1, transport.calls)

        // A car that reports (driving, charging) is asked about every ten minutes, as before.
        now += 2 * 60_000L
        transport.reportMs = now - 5_000L
        repository.fetchVehicles()
        now += VehicleSummaryTracker.REFRESH_AFTER_MS + 1
        tracker.currentOrRefreshed(repository)
        assertEquals(calls + 3, transport.calls)
    }

    @Test
    fun refreshWait_growsWithTheCarsSilence_withinItsLimits() {
        fun wait(silentMs: Long) = VehicleSummaryTracker.refreshAfterMs(
            summaryWith(reportedAtMs = 1_000_000_000L, updatedAtMs = 1_000_000_000L + silentMs)
        )
        assertEquals(VehicleSummaryTracker.REFRESH_AFTER_MS, wait(0L))
        assertEquals(VehicleSummaryTracker.REFRESH_AFTER_MS, wait(15 * 60_000L))
        assertEquals(30 * 60_000L, wait(60 * 60_000L))
        assertEquals(VehicleSummaryTracker.MAX_REFRESH_AFTER_MS, wait(24 * 60 * 60_000L))
        // A car clock ahead of the watch, or no report time at all: the usual wait.
        assertEquals(VehicleSummaryTracker.REFRESH_AFTER_MS, wait(-60_000L))
        assertEquals(
            VehicleSummaryTracker.REFRESH_AFTER_MS,
            VehicleSummaryTracker.refreshAfterMs(summaryWith(reportedAtMs = 0L, updatedAtMs = 5_000_000_000L))
        )
    }

    private fun summaryWith(reportedAtMs: Long, updatedAtMs: Long) = VehicleSummary(
        vehicleId = "veh-1",
        nickname = "Gravity Dream",
        batteryPercent = 72,
        rangeKm = 400.0,
        lockState = LockState.LOCKED,
        isCharging = false,
        isPluggedIn = false,
        updatedAtMs = updatedAtMs,
        reportedAtMs = reportedAtMs
    )

    @Test
    fun olderReportIsRefusedOnce_evenWhenReadsAreFarApart() = runTest {
        signIn()
        transport.reportMs = 2_000_000L
        transport.lockCode = 2
        repository.fetchVehicles()

        // The tile and a dimmed watch read half a minute or more apart. The first older answer
        // is still dropped: the wait counts from that answer, not from the last one taken.
        elapsed += LucidCloudVehicleRepository.OLDER_REPORT_GRACE_MS * 20
        transport.reportMs = 1_000_000L
        transport.lockCode = 1
        try {
            repository.fetchVehicles()
            org.junit.Assert.fail("expected the older report to be dropped")
        } catch (_: com.droid.lucidgravitywatch.repository.SupersededRead) {
        }
        assertEquals(2_000_000L, tracker.current()?.reportedAtMs)
        assertEquals(LockState.LOCKED, tracker.current()?.lockState)

        // A newer report in between starts the wait again.
        transport.reportMs = 2_000_500L
        transport.lockCode = 2
        repository.fetchVehicles()
        elapsed += LucidCloudVehicleRepository.OLDER_REPORT_GRACE_MS * 20
        transport.reportMs = 1_000_000L
        try {
            repository.fetchVehicles()
            org.junit.Assert.fail("expected the older report to be dropped again")
        } catch (_: com.droid.lucidgravitywatch.repository.SupersededRead) {
        }

        // The same older time half a minute later: the clock was set back, and it is taken.
        elapsed += LucidCloudVehicleRepository.OLDER_REPORT_GRACE_MS
        transport.lockCode = 1
        repository.fetchVehicles()
        assertEquals(1_000_000L, tracker.current()?.reportedAtMs)
        assertEquals(LockState.UNLOCKED, tracker.current()?.lockState)
    }

    @Test
    fun refreshWait_staysShortForACarWithACableIn_andNeverPassesOneTileDraw() {
        val silentAllNight = summaryWith(reportedAtMs = 1_000_000_000L, updatedAtMs = 1_000_000_000L + 8 * 60 * 60_000L)

        // A scheduled charge starts without anyone touching the car.
        assertEquals(
            VehicleSummaryTracker.REFRESH_AFTER_MS,
            VehicleSummaryTracker.refreshAfterMs(silentAllNight.copy(isPluggedIn = true))
        )
        assertEquals(
            VehicleSummaryTracker.REFRESH_AFTER_MS,
            VehicleSummaryTracker.refreshAfterMs(silentAllNight.copy(isCharging = true))
        )
        // A tile is drawn every 30 minutes: the reading is asked for again at the next draw.
        assertEquals(30 * 60_000L, VehicleSummaryTracker.refreshAfterMs(silentAllNight))
    }

    @Test
    fun privacyClearsCachedDataSkipsBackgroundReadsAndAllowsOptInAgain() = runTest {
        signIn()
        sessionStore.setSelectedVehicleId("veh-1")
        repository.fetchVehicles()
        assertNotNull(store.load())
        repository.setPrivateSurfaces(true)
        assertNull(store.load())
        assertNull(tracker.currentOrRefreshed(repository))
        assertEquals(1, transport.calls)
        repository.fetchVehicles()
        assertNull(store.load())
        assertNull(tracker.current())
        repository.setPrivateSurfaces(false)
        assertNotNull(tracker.currentOrRefreshed(repository))
        assertEquals(3, transport.calls)
    }

    @Test
    fun privacyDuringRefreshReturnsNoDataAndClearsThePreviousReading() = runTest {
        signIn()
        sessionStore.setSelectedVehicleId("veh-1")
        repository.fetchVehicles()
        assertNotNull(store.load())
        val gate = CompletableDeferred<Unit>()
        transport.gate = gate
        val reader = async { tracker.currentOrRefreshed(repository, maxAgeMs = 0L) }
        testScheduler.runCurrent()
        assertEquals(2, transport.calls)
        repository.setPrivateSurfaces(true)
        gate.complete(Unit)
        assertNull(reader.await())
        assertNull(store.load())
        assertNull(tracker.current())
    }

    /** A GetUserVehicles answer for veh-1 as a waking Gravity gives it: state 12 and no battery block. */
    private fun wakingReply(powerCode: Int = 12, reportMs: Long = 1792113060000L): ByteArray {
        val state = LucidProtobufCodec.ProtoWriter().apply {
            writeIntField(2, powerCode)
            writeBytesField(4, LucidProtobufCodec.ProtoWriter().apply { writeIntField(8, 1) }.toByteArray())
            writeVarintField(5, reportMs)
        }.toByteArray()
        val config = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "50EA1GBA7RA000001")
            writeIntField(2, 2)
            writeStringField(5, "Gravity Dream")
        }.toByteArray()
        val vehicle = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "veh-1")
            writeBytesField(3, config)
            writeBytesField(4, state)
        }.toByteArray()
        return LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, vehicle) }.toByteArray()
    }

    @Test
    fun wakingCarsFirstReport_isNotStored_andIsAskedAboutAgainAfterTheRetryDelay() = runTest {
        signIn()
        repository.fetchVehicles()
        val stored = tracker.current()
        assertNotNull(stored)
        val saves = store.saves

        // The tile is drawn ten minutes later, just as something wakes the car.
        now += VehicleSummaryTracker.REFRESH_AFTER_MS
        transport.reply = wakingReply()
        assertEquals(stored, tracker.currentOrRefreshed(repository))
        assertEquals(saves, store.saves)

        // The next draws do not each ask Lucid again...
        val calls = transport.calls
        now += 1_000L
        assertEquals(stored, tracker.currentOrRefreshed(repository))
        assertEquals(calls, transport.calls)

        // ...but one after the retry delay does, and by then the car has real numbers.
        now += VehicleSummaryTracker.RETRY_DELAY_MS
        transport.reply = null
        transport.lockCode = 1
        transport.reportMs = 1792113070000L
        val after = tracker.currentOrRefreshed(repository)
        assertEquals(calls + 1, transport.calls)
        assertEquals(LockState.UNLOCKED, after?.lockState)
        assertEquals(now, after?.updatedAtMs)
    }

    @Test
    fun partialReportOfACarAlreadyAwake_doesNotStampOldNumbersWithTheTimeOfNow() = runTest {
        signIn()
        repository.fetchVehicles()
        val stored = tracker.current()
        assertNotNull(stored)

        // An hour later the tile is drawn as the owner wakes the car: awake by its state, but
        // with no battery block yet. The repository can fill the gaps from what it read an hour
        // ago, but that is not a new reading.
        now += 60 * 60_000L
        transport.reply = wakingReply(powerCode = 11)
        val shown = tracker.currentOrRefreshed(repository)

        assertEquals(stored, shown)
        assertEquals(stored!!.updatedAtMs, shown?.updatedAtMs)
    }

    @Test
    fun wakingCarReadInANewProcess_doesNotPutZeroPercentOnTheTile() = runTest {
        signIn()
        // Nothing is known about the car yet, and its first answer has no battery reading: awake
        // already (so not state 12), with the battery block still missing.
        transport.reply = wakingReply(powerCode = 11)

        assertNull(tracker.currentOrRefreshed(repository))
        assertEquals(0, store.saves)
        assertNull(tracker.current())

        // Once the car reports a battery level, it is shown.
        now += VehicleSummaryTracker.RETRY_DELAY_MS
        transport.reply = null
        transport.reportMs = 1792113070000L
        val summary = tracker.currentOrRefreshed(repository)
        assertNotNull(summary)
        assertTrue(summary!!.batteryPercent > 0)
    }
}
