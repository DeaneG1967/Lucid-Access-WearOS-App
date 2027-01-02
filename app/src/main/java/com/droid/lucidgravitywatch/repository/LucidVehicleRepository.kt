package com.droid.lucidgravitywatch.repository

import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeAction
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LightAction
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.PollProfile
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringHeaterStatus
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import com.droid.lucidgravitywatch.network.GRPC_UNAUTHENTICATED
import com.droid.lucidgravitywatch.network.GrpcStatus
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.checkSendDeadline
import com.droid.lucidgravitywatch.network.LucidGrpcTransport
import com.droid.lucidgravitywatch.network.LucidSessionExpiredException
import com.droid.lucidgravitywatch.network.pauseMs
import com.droid.lucidgravitywatch.protocol.LucidProtobufCodec
import com.droid.lucidgravitywatch.storage.SessionStore
import com.droid.lucidgravitywatch.util.AppLog
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SupersededRead : java.io.IOException("Vehicle read superseded")

/**
 * A wake-up that was not sent, because one went out to this car a moment ago or because Lucid
 * Cloud refused the last one for asking too often (see [LucidCloudVehicleRepository.sendWakeUp]).
 * Nothing reached Lucid: this is no answer of theirs, and no new reason to slow down.
 *
 * [waitMs] is how long until a wake-up may be sent again. With [refusedByLucid] the wait is the
 * pause after a rate limit; without it a wake-up Lucid accepted is already on its way to the car.
 */
class WakeHeldBackException(val waitMs: Long, val refusedByLucid: Boolean) :
    java.io.IOException("Wake-up held back")

interface LucidVehicleRepository {
    fun getActiveSession(): LucidSession?
    suspend fun restoreSession(): LucidSession? = getActiveSession()

    /** The active session is the demo: a made-up car, and nothing is sent to Lucid. */
    fun isDemoSession(): Boolean = false

    /**
     * Whether a sign-in with these would start the demo and not reach Lucid. The demo has no car
     * to open, so it is let in on a watch without a screen lock (see the view model's `login`).
     */
    fun isDemoSignIn(email: String, password: String): Boolean = false
    fun isFahrenheitPreferred(): Boolean
    fun setFahrenheitPreferred(fahrenheit: Boolean)
    fun getSelectedVehicleId(): String?
    fun setSelectedVehicleId(vehicleId: String)
    fun invalidateReads() {}

    /** See [SessionStore.isMilesPreferred]. */
    fun isMilesPreferred(): Boolean = true
    fun setMilesPreferred(miles: Boolean) {}

    /** See [SessionStore.isPsiPreferred]. */
    fun isPsiPreferred(): Boolean = true
    fun setPsiPreferred(psi: Boolean) {}

    /** See [SessionStore.isScreenLockRequired]. */
    fun isScreenLockRequired(): Boolean = true
    fun setScreenLockRequired(required: Boolean) {}

    /** See [SessionStore.wasSeenWithoutScreenLock]. */
    fun wasSeenWithoutScreenLock(): Boolean = false
    fun setSeenWithoutScreenLock(seen: Boolean) {}

    /** See [SessionStore.isWakeOnOpenEnabled]. */
    fun privateSurfaces(): Boolean = false
    fun setPrivateSurfaces(enabled: Boolean) {}

    fun pollProfile(): PollProfile = PollProfile.BALANCED
    fun savePollProfile(profile: PollProfile) {}

    fun isWakeOnOpenEnabled(): Boolean = true
    fun setWakeOnOpenEnabled(enabled: Boolean) {}

    /** See [SessionStore.isDiagnosticLogEnabled]. Switching it starts or stops the recording. */
    fun isDiagnosticLogEnabled(): Boolean = false
    fun setDiagnosticLogEnabled(enabled: Boolean) {}

    /** Switches the diagnostic log off and removes what it recorded (the wearer signed out). */
    fun eraseDiagnosticLog() {}

    suspend fun login(
        email: String,
        password: String,
        region: LucidRegion
    ): List<GravityVehicleSnapshot>

    suspend fun fetchVehicles(): List<GravityVehicleSnapshot>

    /**
     * Current state of one vehicle via GetVehicleState. Unlike [fetchVehicles] (GetUserVehicles,
     * ~5 calls per server minute) this call had no rate limit at 1 call/second, so it is the one
     * to poll. Identity fields come from [vehicle].
     */
    suspend fun fetchVehicleState(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot
    suspend fun wakeVehicle(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot
    suspend fun setDoorLocks(vehicle: GravityVehicleSnapshot, lockState: LockState): GravityVehicleSnapshot
    suspend fun setFrunkState(vehicle: GravityVehicleSnapshot, doorState: DoorState): GravityVehicleSnapshot
    suspend fun setRearTrunkState(vehicle: GravityVehicleSnapshot, doorState: DoorState): GravityVehicleSnapshot
    suspend fun setChargePortState(vehicle: GravityVehicleSnapshot, doorState: DoorState): GravityVehicleSnapshot
    suspend fun setCabinTemperature(vehicle: GravityVehicleSnapshot, temperatureCelsius: Double?): GravityVehicleSnapshot
    suspend fun setDefrost(vehicle: GravityVehicleSnapshot, defrostState: DefrostState): GravityVehicleSnapshot
    suspend fun setMaxAc(vehicle: GravityVehicleSnapshot, enabled: Boolean): GravityVehicleSnapshot
    /** All windows to the vent position ([vent]) or closed. */
    suspend fun setAllWindows(vehicle: GravityVehicleSnapshot, vent: Boolean): GravityVehicleSnapshot
    /**
     * Sets the seat levels that are given. A level that is null is left out of the request, and
     * that seat stays as it is in the car. [rearHeat] sets all rear seats.
     */
    suspend fun setSeatClimate(
        vehicle: GravityVehicleSnapshot,
        driverHeat: SeatClimateMode?,
        driverVent: SeatClimateMode?,
        passengerHeat: SeatClimateMode?,
        rearHeat: SeatClimateMode? = null,
        passengerVent: SeatClimateMode? = null
    ): GravityVehicleSnapshot

    suspend fun setSteeringWheelHeater(
        vehicle: GravityVehicleSnapshot,
        level: SteeringWheelHeaterLevel
    ): GravityVehicleSnapshot

    suspend fun setBatteryPreconditioning(
        vehicle: GravityVehicleSnapshot,
        status: BatteryPreconStatus
    ): GravityVehicleSnapshot

    suspend fun setChargeLimit(
        vehicle: GravityVehicleSnapshot,
        limitPercent: Int
    ): GravityVehicleSnapshot

    /** AC charging current limit (charge rate) in amps. */
    suspend fun setAcCurrentLimit(vehicle: GravityVehicleSnapshot, amps: Int): GravityVehicleSnapshot

    suspend fun setChargingActive(
        vehicle: GravityVehicleSnapshot,
        active: Boolean
    ): GravityVehicleSnapshot

    suspend fun flashLights(vehicle: GravityVehicleSnapshot)
    suspend fun honkHorn(vehicle: GravityVehicleSnapshot)

    /** Forgets the session on this watch. Pair with [revokeSession] to end it at Lucid as well. */
    fun logout()

    /**
     * Tells Lucid Cloud that [session] (already removed from this watch by [logout]) is signed
     * out, so its tokens stop working. Best effort: the watch is signed out either way.
     */
    suspend fun revokeSession(session: LucidSession) {}
}

/** Starts, stops and removes the diagnostic log (see DiagnosticLog) as its setting changes. */
interface DiagnosticLogSwitch {
    fun set(on: Boolean)
    fun erase()
}

/** Told about the selected car's state whenever it is fetched, and about sign-out. */
interface VehicleStateObserver {
    fun onVehicleState(vehicle: GravityVehicleSnapshot)
    fun onSelectionCleared()

    /** A setting that changes how the car's state is shown (units) was changed. */
    fun onDisplayPreferenceChanged() {}
    fun onPrivacyChanged(enabled: Boolean) {}
}

class LucidCloudVehicleRepository(
    private val transport: LucidGrpcTransport,
    private val sessionStore: SessionStore,
    private val autoWakeSleepingVehicle: Boolean = true,
    /** Feeds the tile and the complication (see VehicleSummaryTracker). */
    private val vehicleStateObserver: VehicleStateObserver? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Time that keeps counting while the watch sleeps. */
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val diagnosticLog: DiagnosticLogSwitch? = null
) : LucidVehicleRepository {

    override suspend fun restoreSession(): LucidSession? =
        withContext(ioDispatcher) { sessionStore.restoreSession() }

    private var demoVehicleSnapshot: GravityVehicleSnapshot = createDefaultDemoVehicle()

    /** Serializes token refreshes so concurrent calls share one GetNewJWTToken. */
    private val sessionRefreshMutex = Mutex()

    /**
     * Token refreshes run here, not in the caller: a caller can give up (the tile has six seconds,
     * a poll ten) just as Lucid answers, and new tokens that are not saved may leave the watch
     * with a refresh token Lucid no longer accepts.
     */
    private val refreshScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    /** The refresh under way and the refresh token it is using; guarded by [sessionRefreshMutex]. */
    private var refreshInFlight: Pair<String, Deferred<LucidSession>>? = null

    // The activity and Wear services can complete reads in a different order than they started.
    private val publicationLock = Any()
    private var loginGeneration = 0L
    // Protected by publicationLock. A skewed watch may see a replacement as expired
    // immediately. Only suppress proactive refresh. Server rejection remains authoritative.
    private var nextClockRefreshMs = Long.MIN_VALUE
    private var nextRead = 0L
    private var publishedRead = 0L
    private var retryReadsAt = Long.MIN_VALUE

    /**
     * No GetUserVehicles before [retryListAt], no GetVehicleState before [retryStateAt]
     * ([elapsedRealtimeMs]): Lucid Cloud refused that very call and named a wait with the answer.
     * Kept apart on purpose. The two are limited differently (GetUserVehicles at about five calls
     * a minute, GetVehicleState not at one call a second), so a wait asked for with one says
     * nothing about the other: a refused list must not stop the reads of the car's state, which
     * would freeze the controls for as long. Guarded by [publicationLock].
     */
    private var retryListAt = Long.MIN_VALUE
    private var retryStateAt = Long.MIN_VALUE
    private var listFlight: CompletableDeferred<List<GravityVehicleSnapshot>>? = null

    private suspend fun <T> recordLimits(call: suspend () -> T): T {
        val generation = synchronized(publicationLock) { loginGeneration }
        try {
            return call()
        } catch (err: LucidApiException) {
            if (err.grpcStatus == 8) synchronized(publicationLock) {
                // The short pause every read keeps after any refusal. A longer wait that Lucid
                // Cloud names with the answer is kept by the call it refused, and by that call
                // only (see retryListAt and readVehicles; a wake-up keeps its own).
                if (loginGeneration == generation) retryReadsAt = elapsedRealtimeMs() + READ_PAUSE_MS
            }
            throw err
        }
    }
    private var lastReport = 0L

    /**
     * No wake-up is sent before this time ([elapsedRealtimeMs]): Lucid Cloud refused the last
     * one for asking too often. Guarded by [publicationLock].
     */
    private var wakeRefusedUntil = Long.MIN_VALUE

    /** When a wake-up last went out to each car ([elapsedRealtimeMs]); guarded by [publicationLock]. */
    private val wakeSentAt = HashMap<String, Long>()

    /** When an answer was first dropped for carrying an older report than [lastReport], or null. */
    private var olderReportSince: Long? = null

    /**
     * The last state taken for each car of this sign-in; guarded by [publicationLock]. A list
     * read fills the sections a waking car leaves out from it, so that the tile, the complication
     * and the vehicle selector are not handed a car at 0 % (see the codec).
     */
    private val lastKnown = HashMap<String, GravityVehicleSnapshot>()

    override fun invalidateReads() {
        synchronized(publicationLock) { listFlight = null; publishedRead = ++nextRead }
    }

    private suspend fun <T> readVehicles(
        list: Boolean,
        snapshots: (T) -> List<GravityVehicleSnapshot>,
        request: suspend () -> T
    ): T {
        val (ticket, generation) = synchronized(publicationLock) {
            val now = elapsedRealtimeMs()
            val retryAt = maxOf(retryReadsAt, if (list) retryListAt else retryStateAt)
            if (now < retryAt) {
                throw LucidApiException(8, "Cooling down", retryAfterMs = retryAt - now)
            }
            ++nextRead to loginGeneration
        }
        val result = try {
            request()
        } catch (err: LucidApiException) {
            if (err.grpcStatus == 8) synchronized(publicationLock) {
                // This call was refused: it waits as long as Lucid Cloud asks, the other read
                // does not. Never earlier than a wait that is already running.
                if (loginGeneration == generation) {
                    val retryAt = elapsedRealtimeMs() + err.pauseMs(READ_PAUSE_MS)
                    if (list) retryListAt = maxOf(retryListAt, retryAt) else retryStateAt = maxOf(retryStateAt, retryAt)
                }
            }
            throw err
        }
        synchronized(publicationLock) {
            if (ticket < publishedRead) throw SupersededRead()
            val vehicles = snapshots(result)
            val saved = sessionStore.getSelectedVehicleId()
            val selected = vehicles.firstOrNull { it.vehicleId == saved }
                ?: if (list) vehicles.singleOrNull() else null
            if (selected != null && selected.vehicleId == saved &&
                selected.lastUpdatedMs in 1L until lastReport
            ) {
                AppLog.i(TAG) {
                    "Report ${(lastReport - selected.lastUpdatedMs) / 1000}s older than the newest one seen"
                }
                // Normally a late answer from a server that lags behind, and dropped. A car or
                // server clock that was set back looks the same and would be dropped for ever,
                // so an older time is taken as the truth once it has kept coming for a while.
                // The clock starts at the first answer dropped, not at the last one taken: reads
                // that are far apart (the tile, a dimmed watch) would otherwise never be checked.
                val now = elapsedRealtimeMs()
                val since = olderReportSince ?: now.also { olderReportSince = it }
                if (now - since < OLDER_REPORT_GRACE_MS) throw SupersededRead()
                lastReport = 0L
                olderReportSince = null
            }
            publishedRead = ticket
            vehicles.forEach { lastKnown[it.vehicleId] = it }
            // An empty list is not proof that the car is gone: keep the choice until a list that
            // has cars in it leaves this one out.
            if (list && selected == null && vehicles.isNotEmpty()) {
                sessionStore.setSelectedVehicleId(null)
                lastReport = 0L
                olderReportSince = null
                vehicleStateObserver?.onSelectionCleared()
            } else if (selected != null) {
                if (selected.vehicleId != saved) {
                    sessionStore.setSelectedVehicleId(selected.vehicleId)
                    lastReport = 0L
                    olderReportSince = null
                }
                lastReport = maxOf(lastReport, selected.lastUpdatedMs)
                olderReportSince = null
                vehicleStateObserver?.onVehicleState(selected)
            }
        }
        return result
    }

    /**
     * The demo sign-in, where nothing is sent to Lucid. Told by the token this app itself gives
     * that session, never by the e-mail address: a real account whose address is the demo one
     * would otherwise have its commands shown as done although no car ever got them.
     */
    private fun isDemoSession(session: LucidSession?): Boolean =
        session?.idToken == DEMO_REVIEWER_TOKEN

    override fun isDemoSession(): Boolean = isDemoSession(sessionStore.loadSession())

    override fun isDemoSignIn(email: String, password: String): Boolean =
        email.trim().equals(DEMO_REVIEWER_EMAIL, ignoreCase = true) && password == DEMO_REVIEWER_PASSWORD

    override fun getActiveSession(): LucidSession? = sessionStore.loadSession()

    override fun isFahrenheitPreferred(): Boolean = sessionStore.isFahrenheitPreferred()

    override fun setFahrenheitPreferred(fahrenheit: Boolean) {
        sessionStore.setFahrenheitPreferred(fahrenheit)
    }

    override fun getSelectedVehicleId(): String? = sessionStore.getSelectedVehicleId()

    override fun setSelectedVehicleId(vehicleId: String) {
        synchronized(publicationLock) {
            if (vehicleId == sessionStore.getSelectedVehicleId()) return
            listFlight = null
            publishedRead = ++nextRead
            lastReport = 0L
            olderReportSince = null
            sessionStore.setSelectedVehicleId(vehicleId)
            vehicleStateObserver?.onSelectionCleared()
        }
    }

    override fun isMilesPreferred(): Boolean = sessionStore.isMilesPreferred()

    override fun setMilesPreferred(miles: Boolean) {
        sessionStore.setMilesPreferred(miles)
        // The tile shows the range in this unit.
        vehicleStateObserver?.onDisplayPreferenceChanged()
    }

    override fun isPsiPreferred(): Boolean = sessionStore.isPsiPreferred()

    override fun setPsiPreferred(psi: Boolean) {
        sessionStore.setPsiPreferred(psi)
    }

    override fun isScreenLockRequired(): Boolean = sessionStore.isScreenLockRequired()

    override fun setScreenLockRequired(required: Boolean) {
        sessionStore.setScreenLockRequired(required)
    }

    override fun wasSeenWithoutScreenLock(): Boolean = sessionStore.wasSeenWithoutScreenLock()

    override fun setSeenWithoutScreenLock(seen: Boolean) {
        sessionStore.setSeenWithoutScreenLock(seen)
    }

    override fun privateSurfaces() = sessionStore.privateSurfaces()

    override fun setPrivateSurfaces(enabled: Boolean) {
        sessionStore.setPrivateSurfaces(enabled)
        vehicleStateObserver?.onPrivacyChanged(enabled)
    }

    override fun pollProfile() = sessionStore.pollProfile()
    override fun savePollProfile(profile: PollProfile) = sessionStore.savePollProfile(profile)

    override fun isWakeOnOpenEnabled(): Boolean = sessionStore.isWakeOnOpenEnabled()

    override fun setWakeOnOpenEnabled(enabled: Boolean) {
        sessionStore.setWakeOnOpenEnabled(enabled)
    }

    override fun isDiagnosticLogEnabled(): Boolean = sessionStore.isDiagnosticLogEnabled()

    override fun setDiagnosticLogEnabled(enabled: Boolean) {
        sessionStore.setDiagnosticLogEnabled(enabled)
        diagnosticLog?.set(enabled)
    }

    override fun eraseDiagnosticLog() {
        setDiagnosticLogEnabled(false)
        diagnosticLog?.erase()
    }

    override suspend fun login(
        email: String,
        password: String,
        region: LucidRegion
    ): List<GravityVehicleSnapshot> {
        val attempt = synchronized(publicationLock) {
            lastKnown.clear()
            nextClockRefreshMs = Long.MIN_VALUE
            ++loginGeneration
        }
        val trimmedEmail = email.trim()
        if (isDemoSignIn(trimmedEmail, password)) {
            val demoSession = LucidSession(
                uid = "demo-reviewer-uid",
                idToken = DEMO_REVIEWER_TOKEN,
                refreshToken = "demo-refresh-token",
                gigyaJwt = "demo-gigya-jwt",
                expiryTimeSec = Int.MAX_VALUE,
                userEmail = DEMO_REVIEWER_EMAIL,
                firstName = "Play",
                lastName = "Reviewer",
                region = region
            )
            demoVehicleSnapshot = createDefaultDemoVehicle()
            finishLogin(attempt, demoSession, listOf(demoVehicleSnapshot))
            return listOf(demoVehicleSnapshot)
        }

        val requestBytes = LucidProtobufCodec.encodeLoginRequest(
            username = trimmedEmail,
            password = password,
            deviceId = sessionStore.getDeviceId()
        )
        val responseBytes = transport.unaryCall(
            region = region,
            serviceMethod = METHOD_LOGIN,
            requestProtobuf = requestBytes,
            bearerToken = null
        )
        val decoded = LucidProtobufCodec.decodeLoginResponse(responseBytes, region)
        if (decoded.session.idToken.isBlank()) {
            throw LucidApiException(
                grpcStatus = 16,
                message = "Authentication failed: Lucid Cloud did not return an ID token."
            )
        }
        // A fallback list read only needs the in-memory reply. Do not publish a partial
        // sign-in to other surfaces while that read can still fail or be cancelled.
        val vehicles = decoded.vehicles.ifEmpty { fetchVehiclesInternal(decoded.session) }
        finishLogin(attempt, decoded.session, vehicles)
        return vehicles
    }

    private suspend fun finishLogin(
        attempt: Long,
        session: LucidSession,
        vehicles: List<GravityVehicleSnapshot>
    ) {
        withContext(ioDispatcher) {
            synchronized(publicationLock) {
                if (attempt != loginGeneration) throw CancellationException("Sign-in superseded")
                sessionStore.saveSession(session)
                autoSelectOnlyVehicle(vehicles)
            }
        }
    }

    /**
     * The saved session, refreshed first when its ID token has run out. Throws
     * [LucidSessionExpiredException] when it can't be refreshed any more.
     */
    private suspend fun ensureValidSession(): LucidSession {
        sessionRefreshMutex.withLock {
            // Re-read inside the lock: a caller that waited here usually finds a session another
            // caller has just refreshed.
            val current = sessionStore.loadSession()
                ?: throw LucidSessionExpiredException("Not signed in to Lucid account.")
            if (isDemoSession(current)) {
                return current
            }
            if (current.isExpired() && current.refreshToken.isNotBlank()) {
                if (synchronized(publicationLock) { nextClockRefreshMs.let { it != Long.MIN_VALUE && elapsedRealtimeMs() < it } }) {
                    return current
                }
                return refreshLocked(current)
            }
            return current
        }
    }

    /**
     * Gets a new ID token after Lucid Cloud rejected [rejected] as unauthenticated, e.g. when the
     * watch's clock is off and the token ran out earlier than expected.
     */
    private suspend fun refreshAfterRejection(rejected: LucidSession): LucidSession {
        sessionRefreshMutex.withLock {
            val current = sessionStore.loadSession()
                ?: throw LucidSessionExpiredException("Not signed in to Lucid account.")
            // Another caller has refreshed it in the meantime.
            if (current.idToken != rejected.idToken) return current
            if (current.refreshToken.isBlank()) throw LucidSessionExpiredException()
            return refreshLocked(current)
        }
    }

    /**
     * New tokens for [current]; call with [sessionRefreshMutex] held. Joins the refresh already
     * under way for the same refresh token, so one that a cancelled caller started is not repeated.
     */
    private suspend fun refreshLocked(current: LucidSession): LucidSession {
        val running = refreshInFlight?.takeIf { it.first == current.refreshToken && it.second.isActive }
        val work = running?.second ?: refreshScope.async { requestNewTokens(current) }
            .also { refreshInFlight = current.refreshToken to it }
        return work.await()
    }

    /** GetNewJWTToken for [current], saved unless the user signed out meanwhile. */
    private suspend fun requestNewTokens(current: LucidSession): LucidSession {
        val resp = try {
            transport.unaryCall(
                region = current.region,
                serviceMethod = METHOD_GET_NEW_JWT_TOKEN,
                requestProtobuf = LucidProtobufCodec.encodeGetNewJwtTokenRequest(current.refreshToken),
                bearerToken = current.idToken
            )
        } catch (err: LucidApiException) {
            if (err.grpcStatus == GRPC_UNAUTHENTICATED) {
                throw LucidSessionExpiredException(cause = err)
            }
            throw err
        }
        val refreshed = LucidProtobufCodec.decodeGetNewJwtTokenResponse(resp, current)
            ?: throw LucidApiException(GrpcStatus.INTERNAL, "Lucid Cloud sent no new token")
        // The user may have signed out (or signed in again) while the refresh was in flight:
        // saving now would bring a signed-out session back.
        withContext(ioDispatcher) {
            // Keep the check and write atomic with logout even when a surface refreshes on IO.
            synchronized(publicationLock) {
                val stored = sessionStore.loadSession()
                if (stored == null || stored.refreshToken != current.refreshToken) {
                    throw LucidSessionExpiredException("Not signed in to Lucid account.")
                }
                sessionStore.saveSession(refreshed)
                nextClockRefreshMs = if (refreshed.isExpired()) elapsedRealtimeMs() + 300_000L else Long.MIN_VALUE
            }
        }
        return refreshed
    }

    /**
     * Runs [block] with a valid session. When Lucid Cloud rejects the session as unauthenticated,
     * it is refreshed and [block] runs once more; a second rejection means the sign-in is no
     * longer usable ([LucidSessionExpiredException]).
     */
    private suspend fun <T> withSession(block: suspend (LucidSession) -> T): T =
        recordLimits { runWithSession(block) }

    private suspend fun <T> runWithSession(block: suspend (LucidSession) -> T): T {
        val session = ensureValidSession()
        if (isDemoSession(session)) return block(session)
        return try {
            block(session)
        } catch (err: LucidSessionExpiredException) {
            throw err
        } catch (err: LucidApiException) {
            if (err.grpcStatus != GRPC_UNAUTHENTICATED) throw err
            val refreshed = refreshAfterRejection(session)
            try {
                block(refreshed)
            } catch (again: LucidApiException) {
                if (again.grpcStatus == GRPC_UNAUTHENTICATED) throw LucidSessionExpiredException(cause = again)
                throw again
            }
        }
    }

    /**
     * Sends one vehicle command (waking the car first when [vehicle] is asleep). Returns true for
     * the demo session, where nothing is sent.
     */
    private suspend fun sendCommand(
        vehicle: GravityVehicleSnapshot,
        serviceMethod: String,
        requestProtobuf: ByteArray
    ): Boolean = withSession { session ->
        requireVehicleId(vehicle)
        val demo = isDemoSession(session)
        if (!demo) {
            // The sign-in may just have been renewed and the car woken: each takes time. A
            // command that is late by now is given up, not sent (see SendDeadline).
            checkSendDeadline()
            ensureAwakeIfRequired(session, vehicle)
            checkSendDeadline()
            transport.unaryCall(
                region = session.region,
                serviceMethod = serviceMethod,
                requestProtobuf = requestProtobuf,
                bearerToken = session.idToken
            )
        }
        demo
    }

    /**
     * A request for a car with no id would name no car at all: an empty string is not written
     * to a request (see the codec), and what Lucid Cloud does with a command for nobody is not
     * known. Such a command, and a wake-up, is refused here, before anything is sent.
     */
    private fun requireVehicleId(vehicle: GravityVehicleSnapshot) {
        if (vehicle.vehicleId.isBlank()) throw LucidApiException(GrpcStatus.NOT_FOUND, "Vehicle has no id")
    }

    override suspend fun fetchVehicles(): List<GravityVehicleSnapshot> {
        val mine = CompletableDeferred<List<GravityVehicleSnapshot>>()
        val shared = synchronized(publicationLock) { listFlight ?: mine.also { listFlight = it } }
        if (shared !== mine) return shared.await()
        try {
            return readList().also { mine.complete(it) }
        } catch (err: Throwable) {
            // A cancelled owner must not cancel a different caller's polling loop.
            mine.completeExceptionally(if (err is CancellationException) SupersededRead() else err)
            throw err
        } finally {
            synchronized(publicationLock) { if (listFlight === mine) listFlight = null }
        }
    }

    private suspend fun readList(): List<GravityVehicleSnapshot> =
        readVehicles(list = true, snapshots = { it }) {
            withSession { session ->
                if (isDemoSession(session)) listOf(demoReport()) else fetchVehiclesInternal(session)
            }
        }

    override suspend fun fetchVehicleState(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot =
        readVehicles(list = false, snapshots = { listOf(it) }) {
            withSession { session ->
                if (isDemoSession(session)) {
                    demoReport()
                } else {
                    val responseBytes = transport.unaryCall(
                        region = session.region,
                        serviceMethod = METHOD_GET_VEHICLE_STATE,
                        requestProtobuf = LucidProtobufCodec.encodeGetVehicleStateRequest(vehicle.vehicleId),
                        bearerToken = session.idToken
                    )
                    LucidProtobufCodec.decodeGetVehicleStateResponse(responseBytes, vehicle)
                }
            }
        }

    /**
     * The demo car as it reports now. It is made up and always there: each read is a report of
     * its own, as an awake car sends them. With the time of its last command for a report time it
     * read as a car that had stopped reporting, and the app held its controls.
     */
    private fun demoReport(): GravityVehicleSnapshot =
        demoVehicleSnapshot.copy(lastUpdatedMs = System.currentTimeMillis()).also { demoVehicleSnapshot = it }

    private suspend fun fetchVehiclesInternal(session: LucidSession): List<GravityVehicleSnapshot> {
        val responseBytes = transport.unaryCall(
            region = session.region,
            serviceMethod = METHOD_GET_USER_VEHICLES,
            requestProtobuf = LucidProtobufCodec.encodeGetUserVehiclesRequest(),
            bearerToken = session.idToken
        )
        return LucidProtobufCodec.decodeGetUserVehiclesResponse(responseBytes) { vehicleId ->
            synchronized(publicationLock) { lastKnown[vehicleId] }
        }
    }

    /**
     * Saves the selection only when the account has a single vehicle; with several vehicles the
     * user picks one in the vehicle selector instead of being handed an arbitrary one.
     */
    private fun autoSelectOnlyVehicle(vehicles: List<GravityVehicleSnapshot>) {
        val onlyVehicle = vehicles.singleOrNull() ?: return
        if (sessionStore.getSelectedVehicleId().isNullOrBlank()) {
            sessionStore.setSelectedVehicleId(onlyVehicle.vehicleId)
        }
    }

    private suspend fun ensureAwakeIfRequired(
        session: LucidSession,
        vehicle: GravityVehicleSnapshot
    ) {
        if (isDemoSession(session)) return
        // Not a car that is asleep installing software: nothing wakes that one unasked.
        if (autoWakeSleepingVehicle && vehicle.powerState.isSleeping &&
            vehicle.powerState != PowerState.SLEEP_UPDATE
        ) {
            try {
                AppLog.i(TAG) { "Command for a car that reads ${vehicle.powerState.name}: wake-up first" }
                sendWakeUp(session, vehicle)
            } catch (held: WakeHeldBackException) {
                // A wake-up is on its way to this car already, or Lucid asked for fewer of them.
                // The command is the wearer's and goes out all the same, without another one.
                AppLog.i(TAG) {
                    "No wake-up with the command: " +
                        if (held.refusedByLucid) "rate-limit pause" else "one was sent a moment ago"
                }
            }
        }
    }

    /**
     * Sends WakeupVehicle, at a pace that holds for the whole app: the screen, a command's own
     * wake-up, and the screen once more after it was closed and opened again all come through
     * here, and the pace is kept in this object, which outlives them.
     *
     * - After Lucid Cloud refused a wake-up for asking too often, none is sent, to any car, for
     *   [WAKE_REFUSED_HOLD_MS]. The allowance is the account's: Lucid's own app, which the owner
     *   may need to wake the car, draws on the same one.
     * - To one car, no second wake-up is sent within [WAKE_MIN_SPACING_MS] of the last: that
     *   one is still on its way, and a car takes about that long to answer.
     *
     * A wake-up that is held back throws [WakeHeldBackException] and sends nothing. Signing out
     * does not end either wait: they are short, and the next sign-in is most often the same account.
     */
    private suspend fun sendWakeUp(session: LucidSession, vehicle: GravityVehicleSnapshot) {
        val sentAt: Long
        synchronized(publicationLock) {
            sentAt = elapsedRealtimeMs()
            if (sentAt < wakeRefusedUntil) {
                throw WakeHeldBackException(wakeRefusedUntil - sentAt, refusedByLucid = true)
            }
            val sinceLast = wakeSentAt[vehicle.vehicleId]?.let { sentAt - it }
            if (sinceLast != null) AppLog.i(TAG) { "Last wake-up to this car: ${sinceLast / 1000}s ago" }
            if (sinceLast != null && sinceLast in 0L until WAKE_MIN_SPACING_MS) {
                throw WakeHeldBackException(WAKE_MIN_SPACING_MS - sinceLast, refusedByLucid = false)
            }
            // Noted before the request, so that two callers at once send one wake-up, not two.
            wakeSentAt[vehicle.vehicleId] = sentAt
        }
        try {
            transport.unaryCall(
                region = session.region,
                serviceMethod = METHOD_WAKEUP_VEHICLE,
                requestProtobuf = LucidProtobufCodec.encodeWakeupVehicleRequest(vehicle.vehicleId),
                bearerToken = session.idToken
            )
        } catch (err: Throwable) {
            synchronized(publicationLock) {
                // Not accepted: there is no wake-up on its way to wait for.
                if (wakeSentAt[vehicle.vehicleId] == sentAt) wakeSentAt.remove(vehicle.vehicleId)
                if (err is LucidApiException && err.grpcStatus == GrpcStatus.RESOURCE_EXHAUSTED) {
                    wakeRefusedUntil = elapsedRealtimeMs() + err.pauseMs(WAKE_REFUSED_HOLD_MS)
                }
            }
            throw err
        }
    }

    override suspend fun wakeVehicle(vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot {
        requireVehicleId(vehicle)
        val demo = withSession { session ->
            val isDemo = isDemoSession(session)
            if (!isDemo) sendWakeUp(session, vehicle)
            isDemo
        }
        val updated = vehicle.copy(
            powerState = PowerState.CLOUD_1,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setDoorLocks(
        vehicle: GravityVehicleSnapshot,
        lockState: LockState
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_DOOR_LOCKS_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeDoorLocksControlRequest(
                vehicleId = vehicle.vehicleId,
                lockState = lockState
            )
        )
        val updated = vehicle.copy(
            lockState = lockState,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setFrunkState(
        vehicle: GravityVehicleSnapshot,
        doorState: DoorState
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_FRONT_CARGO_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeFrontCargoControlRequest(
                vehicleId = vehicle.vehicleId,
                closureState = doorState
            )
        )
        val updated = vehicle.copy(
            frunkState = doorState,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setRearTrunkState(
        vehicle: GravityVehicleSnapshot,
        doorState: DoorState
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_REAR_CARGO_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeRearCargoControlRequest(
                vehicleId = vehicle.vehicleId,
                closureState = doorState
            )
        )
        val updated = vehicle.copy(
            rearTrunkState = doorState,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setChargePortState(
        vehicle: GravityVehicleSnapshot,
        doorState: DoorState
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_CONTROL_CHARGE_PORT,
            requestProtobuf = LucidProtobufCodec.encodeControlChargePortRequest(
                vehicleId = vehicle.vehicleId,
                closureState = doorState
            )
        )
        val updated = vehicle.copy(
            chargePortState = doorState,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setCabinTemperature(
        vehicle: GravityVehicleSnapshot,
        temperatureCelsius: Double?
    ): GravityVehicleSnapshot {
        val power = if (temperatureCelsius == null) HvacPower.OFF else HvacPower.PRECONDITION
        val targetTemp = (temperatureCelsius ?: 0.0).let {
            if (temperatureCelsius == null) 0.0 else it.coerceIn(15.5, 29.5)
        }
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SET_CABIN_TEMPERATURE,
            requestProtobuf = LucidProtobufCodec.encodeSetCabinTemperatureRequest(
                vehicleId = vehicle.vehicleId,
                temperatureCelsius = targetTemp,
                power = power
            )
        )
        val updated = vehicle.copy(
            hvacPower = power,
            targetTempCelsius = if (temperatureCelsius != null) targetTemp else vehicle.targetTempCelsius,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setAllWindows(
        vehicle: GravityVehicleSnapshot,
        vent: Boolean
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_ALL_WINDOW_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeAllWindowControlRequest(
                vehicleId = vehicle.vehicleId,
                vent = vent
            )
        )
        val updated = vehicle.copy(
            windowState = if (vent) WindowState.OPEN else WindowState.CLOSED,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setMaxAc(
        vehicle: GravityVehicleSnapshot,
        enabled: Boolean
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SET_MAX_AC,
            requestProtobuf = LucidProtobufCodec.encodeSetMaxAcRequest(
                vehicleId = vehicle.vehicleId,
                enabled = enabled
            )
        )
        val updated = vehicle.copy(
            maxAcEnabled = enabled,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setDefrost(
        vehicle: GravityVehicleSnapshot,
        defrostState: DefrostState
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_HVAC_DEFROST_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeHvacDefrostControlRequest(
                vehicleId = vehicle.vehicleId,
                defrostState = defrostState
            )
        )
        val updated = vehicle.copy(
            defrostState = defrostState,
            hvacPower = if (defrostState == DefrostState.ON) HvacPower.PRECONDITION else vehicle.hvacPower,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setSeatClimate(
        vehicle: GravityVehicleSnapshot,
        driverHeat: SeatClimateMode?,
        driverVent: SeatClimateMode?,
        passengerHeat: SeatClimateMode?,
        rearHeat: SeatClimateMode?,
        passengerVent: SeatClimateMode?
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SEAT_CLIMATE_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeSeatClimateControlRequest(
                vehicleId = vehicle.vehicleId,
                driverHeat = driverHeat,
                driverVent = driverVent,
                passengerHeat = passengerHeat,
                rearHeat = rearHeat,
                passengerVent = passengerVent
            )
        )
        val updated = vehicle.copy(
            driverSeatHeatMode = driverHeat ?: vehicle.driverSeatHeatMode,
            driverSeatVentMode = driverVent ?: vehicle.driverSeatVentMode,
            passengerSeatHeatMode = passengerHeat ?: vehicle.passengerSeatHeatMode,
            rearSeatHeatMode = rearHeat ?: vehicle.rearSeatHeatMode,
            passengerSeatVentMode = passengerVent ?: vehicle.passengerSeatVentMode,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setSteeringWheelHeater(
        vehicle: GravityVehicleSnapshot,
        level: SteeringWheelHeaterLevel
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_STEERING_WHEEL_HEATER,
            requestProtobuf = LucidProtobufCodec.encodeSteeringWheelHeaterRequest(
                vehicleId = vehicle.vehicleId,
                level = level
            )
        )
        val updated = vehicle.copy(
            steeringHeaterLevel = if (vehicle.hasOnOffSteeringHeater) vehicle.steeringHeaterLevel else level,
            steeringHeaterStatus = if (level == SteeringWheelHeaterLevel.OFF) {
                SteeringHeaterStatus.OFF
            } else {
                SteeringHeaterStatus.ON
            },
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setBatteryPreconditioning(
        vehicle: GravityVehicleSnapshot,
        status: BatteryPreconStatus
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SET_BATTERY_PRECON,
            requestProtobuf = LucidProtobufCodec.encodeSetBatteryPreconRequest(
                vehicleId = vehicle.vehicleId,
                status = status
            )
        )
        val updated = vehicle.copy(
            batteryPreconStatus = status,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setAcCurrentLimit(
        vehicle: GravityVehicleSnapshot,
        amps: Int
    ): GravityVehicleSnapshot {
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SET_AC_CURRENT_LIMIT,
            requestProtobuf = LucidProtobufCodec.encodeSetAcCurrentLimitRequest(
                vehicleId = vehicle.vehicleId,
                amps = amps
            )
        )
        val updated = vehicle.copy(
            sessionAcCurrentLimitAmps = amps,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setChargeLimit(
        vehicle: GravityVehicleSnapshot,
        limitPercent: Int
    ): GravityVehicleSnapshot {
        val clamped = limitPercent.coerceIn(50, 100)
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_SET_CHARGE_LIMIT,
            requestProtobuf = LucidProtobufCodec.encodeSetChargeLimitRequest(
                vehicleId = vehicle.vehicleId,
                limitPercent = clamped
            )
        )
        val updated = vehicle.copy(
            chargeLimitPercent = clamped,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun setChargingActive(
        vehicle: GravityVehicleSnapshot,
        active: Boolean
    ): GravityVehicleSnapshot {
        val action = if (active) ChargeAction.START else ChargeAction.STOP
        val demo = sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_CHARGE_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeChargeControlRequest(
                vehicleId = vehicle.vehicleId,
                action = action
            )
        )
        val updated = vehicle.copy(
            chargeState = if (active) ChargeState.CHARGING else ChargeState.CHARGING_STOPPED,
            chargeRateKw = if (active) 19.2 else 0.0,
            powerState = if (vehicle.powerState.isSleeping) PowerState.CLOUD_1 else vehicle.powerState,
            lastUpdatedMs = System.currentTimeMillis()
        )
        if (demo) demoVehicleSnapshot = updated
        return updated
    }

    override suspend fun flashLights(vehicle: GravityVehicleSnapshot) {
        sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_LIGHTS_CONTROL,
            requestProtobuf = LucidProtobufCodec.encodeLightsControlRequest(
                vehicleId = vehicle.vehicleId,
                action = LightAction.FLASH
            )
        )
    }

    override suspend fun honkHorn(vehicle: GravityVehicleSnapshot) {
        sendCommand(
            vehicle = vehicle,
            serviceMethod = METHOD_HONK_HORN,
            requestProtobuf = LucidProtobufCodec.encodeHonkHornRequest(vehicle.vehicleId)
        )
    }

    override fun logout() {
        synchronized(publicationLock) {
            nextClockRefreshMs = Long.MIN_VALUE
            loginGeneration++
            retryReadsAt = Long.MIN_VALUE
            retryListAt = Long.MIN_VALUE
            retryStateAt = Long.MIN_VALUE
            listFlight = null
            publishedRead = ++nextRead
            lastReport = 0L
            olderReportSince = null
            lastKnown.clear()
            sessionStore.clearSession()
            vehicleStateObserver?.onSelectionCleared()
        }
    }

    override suspend fun revokeSession(session: LucidSession) {
        if (isDemoSession(session)) return
        transport.unaryCall(
            region = session.region,
            serviceMethod = METHOD_LOGOUT,
            requestProtobuf = LucidProtobufCodec.encodeLogoutRequest(sessionStore.getDeviceId()),
            bearerToken = session.idToken
        )
    }

    companion object {
        private const val TAG = "LucidRepo"

        /**
         * How long a report time older than the newest one seen is refused. Long enough to cover
         * a server that lags behind, short enough that a clock set back does not freeze the app.
         */
        const val OLDER_REPORT_GRACE_MS = 30_000L

        /** The shortest time between two wake-ups to one car (see [sendWakeUp]). */
        const val WAKE_MIN_SPACING_MS = 30_000L

        /** No read is sent for this long after one was refused for asking too often. */
        const val READ_PAUSE_MS = 15_000L

        /** How long no wake-up is sent after Lucid Cloud refused one for asking too often. */
        const val WAKE_REFUSED_HOLD_MS = 60_000L

        const val DEMO_REVIEWER_EMAIL = "demo@lucidcars.app"
        const val DEMO_REVIEWER_PASSWORD = "GooglePlayReview2026"
        const val DEMO_REVIEWER_TOKEN = "demo-play-reviewer-token"

        private fun createDefaultDemoVehicle(): GravityVehicleSnapshot = GravityVehicleSnapshot(
            vehicleId = "veh-demo-gravity-01",
            vin = "50EA1GBA7RA000999",
            nickname = "Gravity GT",
            model = VehicleModel.GRAVITY,
            variantName = "Grand Touring",
            paintColorName = "Aurora Green",
            powerState = PowerState.CLOUD_1,
            lockState = LockState.LOCKED,
            walkawayState = WalkawayState.ACTIVE,
            frunkState = DoorState.CLOSED,
            rearTrunkState = DoorState.CLOSED,
            chargePortState = DoorState.CLOSED,
            frontLeftDoor = DoorState.CLOSED,
            frontRightDoor = DoorState.CLOSED,
            rearLeftDoor = DoorState.CLOSED,
            rearRightDoor = DoorState.CLOSED,
            batteryPercent = 84.0,
            remainingRangeKm = 580.0,
            batteryKwh = 100.8,
            batteryCapacityKwh = 120.0,
            batteryPreconStatus = BatteryPreconStatus.OFF,
            chargeState = ChargeState.NOT_CONNECTED,
            chargeLimitPercent = 85,
            chargeRateKw = 0.0,
            chargeRateMph = 0.0,
            sessionMinutesRemaining = 0,
            interiorTempCelsius = 21.0,
            exteriorTempCelsius = 18.0,
            targetTempCelsius = 21.0,
            hvacPower = HvacPower.OFF,
            defrostState = DefrostState.OFF,
            maxAcEnabled = false,
            driverSeatHeatMode = SeatClimateMode.OFF,
            driverSeatVentMode = SeatClimateMode.OFF,
            passengerSeatHeatMode = SeatClimateMode.OFF,
            steeringHeaterLevel = SteeringWheelHeaterLevel.OFF,
            odometerKm = 2400.0,
            softwareVersion = "2.5.12",
            frontLeftTirePressureBar = 3.45,
            frontRightTirePressureBar = 3.45,
            rearLeftTirePressureBar = 3.52,
            rearRightTirePressureBar = 3.52,
            batteryHealthPercent = 98.0,
            lastUpdatedMs = System.currentTimeMillis()
        )

        const val METHOD_LOGIN = "/mobilegateway.protos.LoginSession/Login"
        const val METHOD_GET_NEW_JWT_TOKEN = "/mobilegateway.protos.LoginSession/GetNewJWTToken"
        const val METHOD_LOGOUT = "/mobilegateway.protos.LoginSession/Logout"
        const val METHOD_GET_USER_VEHICLES = "/mobilegateway.protos.LoginSession/GetUserVehicles"
        const val METHOD_GET_VEHICLE_STATE = "/mobilegateway.protos.VehicleStateService/GetVehicleState"
        const val METHOD_WAKEUP_VEHICLE = "/mobilegateway.protos.VehicleStateService/WakeupVehicle"
        const val METHOD_DOOR_LOCKS_CONTROL = "/mobilegateway.protos.VehicleStateService/DoorLocksControl"
        const val METHOD_FRONT_CARGO_CONTROL = "/mobilegateway.protos.VehicleStateService/FrontCargoControl"
        const val METHOD_REAR_CARGO_CONTROL = "/mobilegateway.protos.VehicleStateService/RearCargoControl"
        const val METHOD_CONTROL_CHARGE_PORT = "/mobilegateway.protos.VehicleStateService/ControlChargePort"
        const val METHOD_SET_CABIN_TEMPERATURE = "/mobilegateway.protos.VehicleStateService/SetCabinTemperature"
        const val METHOD_HVAC_DEFROST_CONTROL = "/mobilegateway.protos.VehicleStateService/HvacDefrostControl"
        const val METHOD_SET_MAX_AC = "/mobilegateway.protos.VehicleStateService/SetMaxAC"
        const val METHOD_ALL_WINDOW_CONTROL = "/mobilegateway.protos.VehicleStateService/AllWindowControl"
        const val METHOD_SEAT_CLIMATE_CONTROL = "/mobilegateway.protos.VehicleStateService/SeatClimateControl"
        const val METHOD_STEERING_WHEEL_HEATER = "/mobilegateway.protos.VehicleStateService/SteeringWheelHeater"
        const val METHOD_SET_BATTERY_PRECON = "/mobilegateway.protos.VehicleStateService/SetBatteryPrecon"
        const val METHOD_SET_CHARGE_LIMIT = "/mobilegateway.protos.VehicleStateService/SetChargeLimit"
        const val METHOD_SET_AC_CURRENT_LIMIT = "/mobilegateway.protos.VehicleStateService/SetACCurrLimit"
        const val METHOD_CHARGE_CONTROL = "/mobilegateway.protos.VehicleStateService/ChargeControl"
        const val METHOD_LIGHTS_CONTROL = "/mobilegateway.protos.VehicleStateService/LightsControl"
        const val METHOD_HONK_HORN = "/mobilegateway.protos.VehicleStateService/HonkHorn"
    }
}

