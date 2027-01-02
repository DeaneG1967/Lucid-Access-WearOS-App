package com.droid.lucidgravitywatch.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.storage.SecretUnavailableException
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.ClimateSeat
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateKind
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SeatClimateSettings
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.network.CommandNotSentException
import com.droid.lucidgravitywatch.network.LucidApiException
import com.droid.lucidgravitywatch.network.SendDeadline
import com.droid.lucidgravitywatch.network.GrpcStatus
import com.droid.lucidgravitywatch.network.LucidSessionExpiredException
import com.droid.lucidgravitywatch.network.pauseMs
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.repository.LucidVehicleRepository
import com.droid.lucidgravitywatch.repository.WakeHeldBackException
import com.droid.lucidgravitywatch.storage.LockCanary
import com.droid.lucidgravitywatch.storage.NoLockCanary
import com.droid.lucidgravitywatch.storage.armAndCheck
import com.droid.lucidgravitywatch.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.math.abs

/** The watch screens: the home dashboard and the pages it drills down into. */
enum class WatchPage(val title: String) {
    HOME("Home"),
    CLIMATE("Climate"),
    CHARGING("Charging"),
    FLONK("Flonk"),
    SEAT_HEAT("Seat Heat"),
    SEAT_COOLING("Seat Cooling"),
    SETTINGS("Details");

    /** Where back/swipe-back goes from this page. */
    val parent: WatchPage
        get() = when (this) {
            SEAT_HEAT, SEAT_COOLING -> CLIMATE
            else -> HOME
        }
}

data class CommandOutcome(val label: String, val result: CommandResult)
enum class CommandResult { CONFIRMED, ACCEPTED, FAILED, UNCONFIRMED }

data class GravityWatchUiState(
    val isRestoringSession: Boolean = false,
    val restoreUnavailable: Boolean = false,
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val isCommandPending: Boolean = false,
    val isInteractive: Boolean = false,
    val isAmbient: Boolean = false,
    val isPolling: Boolean = false,
    val currentPollIntervalMs: Long = GravityWatchViewModel.IDLE_POLL_INTERVAL_MS,
    val selectedRegion: LucidRegion = LucidRegion.US,
    val useFahrenheit: Boolean = true,
    /** Distances in miles, else kilometres. */
    val useMiles: Boolean = true,
    /** Tire pressure in PSI, else Bar. */
    val usePsi: Boolean = true,
    /** Opening commands (unlock, frunk, trunk, vent windows, charge port) need a watch screen lock. */
    val requireScreenLock: Boolean = true,
    /** Newest first, for this vehicle and this session only. Never persisted or logged. */
    val recentCommands: List<CommandOutcome> = emptyList(),
    val privateSurfaces: Boolean = false,
    /** Opening the app wakes a sleeping car by itself; when off the user taps "Car asleep". */
    val wakeOnOpen: Boolean = true,
    /** The diagnostic log is switched on (see DiagnosticLog). Off unless the wearer turns it on. */
    val diagnosticLog: Boolean = false,
    val watchBezelFrameEnabled: Boolean = true,
    val currentPage: WatchPage = WatchPage.HOME,
    val userEmail: String = "",
    val userDisplayName: String = "",
    val vehicles: List<GravityVehicleSnapshot> = emptyList(),
    val selectedVehicleId: String? = null,
    val statusBanner: String? = null,
    val errorMessage: String? = null,
    /** True when the most recent Lucid Cloud fetch succeeded, i.e. [vehicles] reflects the car. */
    val hasFreshTelemetry: Boolean = false,
    /** Monotonic time of the accepted cloud read for this vehicle. */
    val readAtElapsedMs: Long? = null,
    val isWakingVehicle: Boolean = false,
    /**
     * A wake-up is being sent or was accepted a moment ago, whatever the car's report says.
     * [isWakingVehicle] is for a car that reads as asleep or silent; this one also holds for a
     * wake-up the wearer asked for on the Details page for a car that reads as awake.
     */
    val isWakeRequestUnderWay: Boolean = false,
    val isWakeSettling: Boolean = false,
    /** Label of the command whose effect on the car has not been confirmed yet. */
    val awaitingVehicleStateLabel: String? = null,
    /** True while the user has opened the vehicle selector to swap cars. */
    val isSelectingVehicle: Boolean = false,
    /** True after Lucid Cloud rejected a call as rate-limited, until the next successful fetch. */
    val isRateLimited: Boolean = false,
    /**
     * True while the active car keeps sending new reports (see GravityWatchViewModel's report
     * tracking). A charging car stays online in SLEEP_CHARGE without ever reporting an awake state.
     */
    val hasLiveReports: Boolean = false,
    /**
     * The active car's newest report is more than [GravityWatchViewModel.REPORT_SILENT_AFTER_MS]
     * old by the watch's clock. With no new reports arriving either, what the car is doing now is
     * not known: it may have driven off since.
     */
    val isReportOld: Boolean = false,
    /**
     * The active car's newest report is more than [GravityWatchViewModel.REPORT_QUIET_AFTER_MS]
     * old and no new one is arriving: the car has stopped talking to Lucid's cloud, for a moment
     * or because it is on its way to sleep. A car that is awake sends a report every few seconds.
     * Lucid Cloud answers "OK" to a command for a car that has stopped, and the car never gets
     * it. A car whose last report says "awake" therefore takes no commands while this holds (see
     * [isVehicleReachable]): it is woken first, like a car that reports "asleep".
     */
    val isCarQuiet: Boolean = false,
    /**
     * The reports of a car that does not report an awake state are taken for those of a car
     * that is online: at once when it is plugged in (a Gravity that charges reports SLEEP_CHARGE
     * throughout, with a new report every 1-3 s), and otherwise only when they have kept
     * arriving for [GravityWatchViewModel.STEADY_REPORTS_AFTER_MS].
     *
     * In a log of 2027-01-01 a car that was not plugged in answered a wake-up with ten seconds
     * of reports that said SLEEP, and went silent again. Those passed for a car that is online:
     * "Waking car…" went away, the controls were free, the count of wake-ups began anew, and
     * the next wake-up waited 52 s, until the reports were 30 s old.
     */
    val hasSteadyReports: Boolean = false,
    /**
     * Goes up each time the watch stops being looked at (screen off, app left). The screens tie
     * their open questions and editors to it, so "Unlock Doors?" never waits for the next person
     * who raises the wrist.
     */
    val promptEpoch: Int = 0,
    /**
     * Seat levels tapped in on the seat diagram: held for [GravityWatchViewModel.SEAT_TAP_SETTLE_MS]
     * after the last tap, then sent, and shown until the car confirms them. Null when none.
     */
    val seatDraft: SeatClimateSettings? = null,
    /** Steering heater level tapped in on the seat diagram; handled like [seatDraft]. */
    val steeringDraft: SteeringWheelHeaterLevel? = null,
    /**
     * A honk or a flash was sent within the last [GravityWatchViewModel.SIGNAL_COOLDOWN_MS]:
     * neither is sent again until it is over, and the two buttons are dimmed meanwhile.
     */
    val isSignalCoolingDown: Boolean = false,
    /** Status text ("Honking horn…" / "Flashing headlights…") kept on the Flonk page until cooldown expires. */
    val signalCooldownLabel: String? = null,
    /** Signed in to the demo: the car is made up and no command reaches Lucid. */
    val isDemoSession: Boolean = false
) {
    /**
     * The vehicle being controlled: the user's saved choice, or the only vehicle on the account.
     * Null when the account has several vehicles and none has been chosen yet.
     */
    val activeVehicle: GravityVehicleSnapshot?
        get() = vehicles.firstOrNull { it.vehicleId == selectedVehicleId }
            ?: vehicles.singleOrNull()

    val hasMultipleVehicles: Boolean
        get() = vehicles.size > 1

    /** True when the vehicle selector should be shown instead of the dashboard. */
    val needsVehicleSelection: Boolean
        get() = isAuthenticated && hasMultipleVehicles && (isSelectingVehicle || activeVehicle == null)

    /**
     * The active car reports an awake state and is still sending reports (see [isCarQuiet]), or
     * it reports another state and is evidently online because its reports keep arriving
     * ([hasSteadyReports]: a few seconds of them are not that).
     */
    val isVehicleReachable: Boolean
        get() = if (activeVehicle?.powerState?.isAwake == true) !isCarQuiet
        else hasLiveReports && hasSteadyReports

    /**
     * Why vehicle controls are frozen, or null when the car is awake and its status is known.
     *
     * While the app is on screen without being interactive ([isAmbient]: the screen dimmed by
     * the always-on display, or the app covered) this is [GravityWatchViewModel.AMBIENT_MESSAGE]
     * however fresh the state is. Such a screen is refreshed rarely or not at all, for as long as
     * it stays up: what it shows must not pass for the car's state now ("Locked", so I walk away).
     */
    val controlsLockedReason: String?
        get() = lockedReason(unwatched = isAmbient)

    /**
     * [controlsLockedReason] for sending a command, whatever the screen shows: a command already
     * on its way (seat taps go out a moment after the last tap) is not dropped because the wrist
     * went down meanwhile.
     */
    val commandLockedReason: String?
        get() = lockedReason(unwatched = false)

    private fun lockedReason(unwatched: Boolean): String? {
            val vehicle = activeVehicle ?: return "No vehicle"
            return when {
                awaitingVehicleStateLabel != null -> "$awaitingVehicleStateLabel…"
                isCommandPending -> "Sending command…"
                unwatched -> GravityWatchViewModel.AMBIENT_MESSAGE
                !hasFreshTelemetry -> GravityWatchViewModel.READING_CAR_MESSAGE
                isWakeSettling -> "Waking car…"
                !isVehicleReachable -> when {
                    isWakingVehicle -> "Waking car…"
                    vehicle.powerState.isUpdating -> "Car updating"
                    vehicle.powerState.isSleeping -> "Car asleep"
                    // The last report says "awake", and the car has sent none since.
                    vehicle.powerState.isAwake -> GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE
                    // No power state in the report, or one this app does not know: that is not
                    // "asleep". The line can be tapped to wake the car all the same.
                    else -> "Status unknown"
                }
                else -> null
            }
        }

    val areControlsLocked: Boolean
        get() = controlsLockedReason != null

    /**
     * The car answers, but its report has no reading of the frunk or the trunk: a Gravity's
     * first reports after a wake are like that, and the home screen holds what opens the car and
     * its other pages until both are known. Said on the home screen's status line
     * ([GravityWatchViewModel.READING_CAR_MESSAGE]): buttons that are held with nothing on the
     * screen to say why pass for a watch that ignores its taps. Locking is not held by it.
     */
    val hatchesUnknown: Boolean
        get() = activeVehicle?.let {
            it.frunkState == DoorState.UNKNOWN || it.rearTrunkState == DoorState.UNKNOWN
        } == true

    /**
     * Why the commands that are dangerous on a moving car (unlock, open the frunk, the trunk or
     * the charge port, move the windows, honk, flash) are refused although the other controls
     * work: the car is being driven. Also named for a car that has gone silent and may be driven:
     * that one takes no command at all (see [isCarQuiet]), and this is what its lines say.
     */
    val drivingHazardReason: String?
        get() {
            val vehicle = activeVehicle ?: return null
            return when {
                // Asked first: an old report that says "in gear" says nothing about now either.
                // The car may have lost its signal while driving, then parked and gone to sleep;
                // named "in gear" it was never woken and stayed "in gear" on the watch for good.
                isReportOld && !hasLiveReports -> GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE
                vehicle.isInMotion -> GravityWatchViewModel.CAR_MOVING_MESSAGE
                else -> null
            }
        }

    /**
     * The car is asleep, says nothing of its power state, or has gone silent ("No recent
     * report"), and nothing is trying to wake it: the user can ask for a wake-up.
     */
    val canWakeManually: Boolean
        get() = activeVehicle != null && awaitingVehicleStateLabel == null && !isCommandPending &&
            hasFreshTelemetry && !isAmbient && !isWakingVehicle &&
            (!isVehicleReachable || drivingHazardReason == GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE)
}

/** A poll abandoned after [GravityWatchViewModel.POLL_TIMEOUT_MS] without an answer. */
private class PollTimedOut : SocketTimeoutException(
    "No answer from Lucid Cloud within ${GravityWatchViewModel.POLL_TIMEOUT_MS / 1000}s"
)

/**
 * The second request of a two-request action failed after the first one went through. Carries
 * the label of the request that failed, so that the message names it and not the action as a
 * whole ("Steering Heat On failed", when the seats were set). [cause] is the failure itself.
 */
private class CommandStepFailed(val stepLabel: String, override val cause: Throwable) : Exception(cause)

/** A state change a command should produce, described for the log. */
private class ExpectedCondition(
    val description: String,
    val isMet: (GravityVehicleSnapshot) -> Boolean,
    /**
     * For a command made of two requests: the label of the one request the car's newest state
     * does not show, when it shows the other. Null when it shows neither, or for a command that
     * is one request. Used to say which half was not confirmed.
     */
    val unconfirmedPart: ((GravityVehicleSnapshot) -> String?)? = null
)

/** How a command ended, for feedback the user can feel without looking at the watch. */
enum class CommandFeedback {
    /**
     * The car did what was asked: it reported the new state. For flash and honk, which change no
     * state the car reports, Lucid Cloud accepted the command.
     */
    CONFIRMED,
    /**
     * The command failed, was refused, or the car never confirmed it; or it was done and the
     * result needs a look all the same (the car locked with a door open).
     */
    FAILED
}

class GravityWatchViewModel(
    private val repository: LucidVehicleRepository,
    /** Whether the watch has a screen lock (PIN or pattern); see [GravityWatchUiState.requireScreenLock]. */
    private val isDeviceSecure: () -> Boolean = { true },
    /**
     * The watch's wall clock, for the age of a report (see [GravityWatchUiState.isReportOld]).
     * Null leaves reports unaged; the app always passes one.
     */
    private val wallClockMs: (() -> Long)? = null,
    /**
     * Tells whether the watch's screen lock was taken off since the password was last entered
     * (see [isScreenLockTrusted]). Without one, only what the app itself saw counts.
     */
    private val lockCanary: LockCanary = NoLockCanary,
    /** Monotonic watch time; only ever compared with itself, never with Lucid's report times. */
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() }
) : ViewModel() {

    companion object {
        // Polling uses GetVehicleState, which showed no rate limit at 1 call/second. GetUserVehicles
        // (~5 calls per server minute) is only used to list the account's vehicles.
        const val IDLE_POLL_INTERVAL_MS = 3_000L

        /**
         * A report older than this, from a car that sends no new ones, says nothing about now.
         * Long enough for a watch clock that is a little off; a car that is online reports every
         * few seconds and is recognised by that, whatever the clocks say.
         */
        const val REPORT_SILENT_AFTER_MS = 5 * 60_000L
        /**
         * A car that is awake sends a report every one to three seconds. One whose newest report
         * is older than this, with no new one seen for as long, has stopped talking to Lucid's
         * cloud (see [GravityWatchUiState.isCarQuiet]): it has missed two reports at least.
         *
         * It was fifteen seconds at first. A Gravity that stays awake goes silent for about a
         * minute now and then, and an unlock tapped fifteen seconds into such a minute was
         * accepted by Lucid Cloud and lost, a moment before the controls were held. The sooner
         * the silence is noticed, the fewer taps fall into it; a tap in its first seconds
         * cannot be told from one to a car that is listening.
         */
        const val REPORT_QUIET_AFTER_MS = 6_000L
        /**
         * A car whose last report says "awake" and that has sent none for this long is woken
         * unasked, like one that reports "asleep" (see [wakeIfAsleep]): it is on its way to
         * sleep, or there already. Before that its silence may be a link that comes back by
         * itself, and the line can be tapped.
         */
        const val REPORT_QUIET_WAKE_AFTER_MS = 60_000L
        const val CAR_MOVING_MESSAGE = "Car is in gear"
        /** What the regular read of the car's state is called in the log. */
        private const val POLL_SOURCE = "poll"
        const val KEEP_CLIMATE_ON_MESSAGE = "Keep Climate is on"

        /** Away for longer than this, the app comes back on its home screen. */
        const val RETURN_HOME_AFTER_MS = 60_000L

        /**
         * A command must leave the watch within this long of the tap, or it is given up and
         * reported as not sent (see [SendDeadline]). Calls normally take well under a second; a
         * renewed sign-in and a wake-up ahead of the command take a few.
         */
        const val COMMAND_SEND_WINDOW_MS = 20_000L
        const val NOT_SENT_IN_TIME_MESSAGE = "Not sent in time"

        /**
         * Back after longer than this, a command still waiting for the car's confirmation is
         * settled with one fresh read instead of the rest of its waiting time.
         */
        const val STALE_CONFIRMATION_AFTER_MS = 2 * 60_000L
        private const val GRPC_CANCELLED = 1
        private const val GRPC_INVALID_ARGUMENT = 3
        private const val GRPC_FAILED_PRECONDITION = 9
        private const val GRPC_ABORTED = 10
        private const val GRPC_DATA_LOSS = 15
        const val NO_RECENT_REPORT_MESSAGE = "No recent report"
        /** The car's state is not known well enough to act on yet: no read, or a partial report. */
        const val READING_CAR_MESSAGE = "Reading car status…"
        const val FAST_POLL_INTERVAL_MS = 1_000L
        const val AMBIENT_POLL_INTERVAL_MS = 30_000L
        const val RATE_LIMITED_POLL_INTERVAL_MS = 15_000L
        /** How long polling stays at [FAST_POLL_INTERVAL_MS] after a command is sent. */
        const val FAST_POLL_WINDOW_MS = 30_000L
        /** Longest fast polling while waiting for a started charge to begin (see [pollFastUntil]). */
        const val CHARGE_START_FAST_POLL_MAX_MS = 120_000L
        /** Longest fast polling while a waking Gravity's reports settle (see [WakeSettleTracker]). */
        const val WAKE_SETTLE_MAX_MS = 20_000L
        /** How long polling stays at [RATE_LIMITED_POLL_INTERVAL_MS] after a rate-limit error. */
        const val RATE_LIMIT_BACKOFF_MS = 60_000L
        const val STATE_CONFIRMATION_TIMEOUT_MS = 45_000L
        /**
         * How long the car is watched for a command's effect when Lucid Cloud never answered the
         * request (it timed out or the connection dropped): the command may have gone through all
         * the same. A car that got it acts within seconds, so this is shorter than
         * [STATE_CONFIRMATION_TIMEOUT_MS]; the request itself has already used up its own timeout.
         */
        const val UNANSWERED_COMMAND_CONFIRMATION_MS = 20_000L
        /**
         * A lock or unlock that Lucid Cloud accepted shows on a car that got it within a few
         * seconds (one to four in every log so far). A car that has been reporting for this long
         * since, and still shows the old state, did not get it: see [sendLockAgainIfLost].
         */
        const val LOCK_SECOND_TRY_AFTER_MS = 6_000L
        /** How long the car is watched for the effect of a lock or unlock that was sent once more. */
        const val LOCK_SECOND_TRY_CONFIRMATION_MS = 20_000L
        /**
         * A lock is sent a second time within this long of the tap, and no later: what the
         * wearer asked for two minutes ago is not what they are asking for now.
         */
        const val LOCK_SECOND_TRY_WINDOW_MS = 2 * 60_000L
        /**
         * The same for an unlock, and much shorter, for this one opens the car: about as long
         * as a watch stays lit after a tap. The screen is kept on while a command waits (see
         * [COMMAND_SCREEN_ON_MAX_MS]), so a lit screen does not say that anyone is looking;
         * the time since the tap does. Later than this the car may have been opened with the
         * key and locked again by walking away, which the watch cannot know of a car that was
         * silent: it would be opened behind its owner's back.
         */
        const val UNLOCK_SECOND_TRY_WINDOW_MS = 20_000L
        /**
         * The screen is kept on while a command waits for the car, for this long at the most:
         * longer than any wait lasts, so that it only matters if one should fail to end.
         */
        const val COMMAND_SCREEN_ON_MAX_MS = 150_000L
        /**
         * How long a command error stays on screen. Polls succeed every 1-3 s and used to wipe it
         * before it could be read. Only time while the app is interactive counts: with the screen
         * dimmed or off, or the app left, nobody is reading it.
         */
        const val COMMAND_ERROR_HOLD_MS = 10_000L
        /**
         * When the watch comes back to the app with a car state older than this, the controls stay
         * frozen until a fresh one arrives: the car may have been locked, opened or driven since.
         */
        const val TELEMETRY_STALE_AFTER_MS = 15_000L
        const val WAKE_RETRY_INTERVAL_MS = LucidCloudVehicleRepository.WAKE_MIN_SPACING_MS
        /**
         * How soon a wake-up is tried again when the request itself failed: nothing reached the
         * car, so there is no wake to wait [WAKE_RETRY_INTERVAL_MS] for. Once only: a second
         * failure in a row, and each one after it, waits [WAKE_RETRY_INTERVAL_MS] like a wake-up
         * that was sent. Lucid Cloud drops a request now and then, and then the next one goes
         * through; when it keeps failing, asking every five seconds only adds to the trouble.
         */
        const val WAKE_FAILED_RETRY_MS = 5_000L
        /**
         * The app wakes the car by itself only for this long after it came to the screen (see
         * [autoWakeWindowStartMs]). "Wake car on open" is about opening the app. An app that is
         * left in front, on a watch that keeps it there, would otherwise wake the car again at
         * every look for hours, and a car that is kept awake draws on its drive battery all the
         * while. After this the line reads "Car asleep", and a tap wakes the car.
         */
        const val AUTO_WAKE_WINDOW_MS = 10 * 60_000L

        /** Failed wake-ups count as "in a row" when they are no further apart than this. */
        const val WAKE_FAILURE_MEMORY_MS = 5 * 60_000L
        /**
         * A car whose last report shows its drive battery at or below this, and not charging, is
         * not woken unasked (see [isTooLowToWakeUnasked]). The wearer can still wake it by hand.
         */
        const val AUTO_WAKE_MIN_BATTERY_PERCENT = 5.0
        /**
         * Automatic wake-ups sent in a row while the car stays unreachable. After these the app
         * stops trying (and drops back to idle polling) until the user asks, or comes back to the
         * watch after [AUTO_WAKE_NEW_ROUND_AFTER_MS]: a car out of coverage would otherwise be
         * sent a wake-up every 30 s, and polled every second, for as long as the app is on screen.
         */
        const val MAX_AUTO_WAKE_ATTEMPTS = 3
        /**
         * Away from the watch for longer than this, a look at it starts a new round of
         * [MAX_AUTO_WAKE_ATTEMPTS]. A shorter time away is the same look: the screen of a watch
         * dims after a few seconds, and someone waiting for a car to wake brings it back again
         * and again. Counted anew at each of those, the three were no limit at all (log of
         * 2027-01-01: four wake-ups, each one "1 of 3").
         */
        const val AUTO_WAKE_NEW_ROUND_AFTER_MS = RETURN_HOME_AFTER_MS
        /** A poll that takes longer than this is abandoned and counted as failed. */
        const val POLL_TIMEOUT_MS = 10_000L
        /** Longest wait between polls while they keep failing. */
        const val MAX_FAILURE_BACKOFF_MS = 30_000L
        /**
         * A car counts as online when two consecutive new reports are at most this far apart in
         * Lucid's server clock. Awake and charging cars report every 1-3 s; a sleeping car's report
         * time stayed frozen for 78 s of polling, so one check-in alone never qualifies.
         */
        const val LIVE_REPORT_MAX_SPACING_MS = 10_000L
        /** Live status lapses when no new report has arrived for this long (watch time). */
        const val LIVE_REPORT_STALE_AFTER_MS = 30_000L
        /**
         * For how long the reports of a car that says "asleep" and is not plugged in must keep
         * arriving before it is taken for online (see [GravityWatchUiState.hasSteadyReports]).
         * About twice the ten seconds of reports that a car which stayed asleep was seen to
         * send after a wake-up, and less than [WAKE_RETRY_INTERVAL_MS]: a car that is online is
         * found to be before another wake-up is due.
         */
        const val STEADY_REPORTS_AFTER_MS = 20_000L
        /** Cabin setpoint range accepted by SetCabinTemperature (about 60-85 °F). */
        const val MIN_CABIN_TEMP_C = 15.5
        const val MAX_CABIN_TEMP_C = 29.5
        const val MIN_CHARGE_LIMIT_PERCENT = 50
        const val MAX_CHARGE_LIMIT_PERCENT = 100
        /**
         * Charge rate (AC current limit) range offered on the watch. 80 A is what a Lucid Air
         * reported on an 80 A charger; 10 A is a guess at the low end, to see what the car accepts.
         */
        const val MIN_CHARGE_CURRENT_AMPS = 10
        const val MAX_CHARGE_CURRENT_AMPS = 80

        /** The highest charge rate to offer: what the car says is available, up to [MAX_CHARGE_CURRENT_AMPS]. */
        fun maxChargeCurrentAmps(vehicle: GravityVehicleSnapshot): Int =
            vehicle.acCurrentLimitAmps
                .takeIf { it > 0 }
                // A supply below the lowest rate that can be set (6 A, 8 A) offers that lowest
                // rate, not the full 80 A.
                ?.coerceIn(MIN_CHARGE_CURRENT_AMPS, MAX_CHARGE_CURRENT_AMPS)
                ?: MAX_CHARGE_CURRENT_AMPS

        /**
         * The car's last report shows its drive battery at [AUTO_WAKE_MIN_BATTERY_PERCENT] or
         * less, and the car is not charging. Such a car is not woken unasked, and what draws on
         * the battery (climate, Max A/C, defrost, battery preconditioning) is asked about before
         * it is started from the watch. A level this report does not carry says nothing.
         */
        fun isBatteryNearlyEmpty(vehicle: GravityVehicleSnapshot): Boolean =
            vehicle.hasBatteryReading && vehicle.batteryPercent <= AUTO_WAKE_MIN_BATTERY_PERCENT &&
                !vehicle.chargeState.isActivelyCharging

        /** The charge rate belongs to a charging session: a cable in, or a rate the car reports. */
        fun canSetChargeRate(vehicle: GravityVehicleSnapshot): Boolean =
            vehicle.chargeState.isCablePluggedIn || vehicle.sessionAcCurrentLimitAmps > 0
        /** Seat diagram taps are sent once there has been no tap for this long. */
        const val SEAT_TAP_SETTLE_MS = 1_500L
        private const val GRPC_RESOURCE_EXHAUSTED = GrpcStatus.RESOURCE_EXHAUSTED
        private const val RATE_LIMITED_TEXT = "Rate limited, retrying"
        /** A wake-up in the list of recent commands. */
        const val WAKE_LABEL = "Wake"
        private const val START_CHARGE_LABEL = "Starting Charge"
        /** Shown when an opening command is refused because the watch has no screen lock. */
        const val SCREEN_LOCK_NEEDED_MESSAGE = "Watch screen lock needed"
        /**
         * Shown when an opening command is refused although the watch has a screen lock: the
         * watch was seen without one since the last sign-in with the password, so the lock may
         * be somebody else's.
         */
        const val SCREEN_LOCK_NOT_TRUSTED_MESSAGE = "Watch lock is new. Sign in again."
        /** Shown when turning the screen lock requirement off is refused. */
        const val LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE = "Sign in again to turn this off"
        /**
         * How long after a sign-in with the password the screen lock requirement may be turned
         * off on a watch whose lock is not trusted.
         */
        const val LOCK_SETTING_AFTER_SIGN_IN_MS = 10 * 60_000L
        /** Shown while the watch display is dimmed in ambient mode. */
        const val AMBIENT_MESSAGE = "Tap screen to wake app"
        /** Shown on the sign-in screen after the session could not be refreshed. */
        const val SESSION_EXPIRED_MESSAGE = "Sign-in expired. Sign in again."
        /**
         * After a honk or a flash has been sent (accepted or failed alike) neither is sent again
         * for this long. Both go out on a single tap: a sleeve or a pocket brushing the page must
         * not sound the horn in a volley.
         */
        const val SIGNAL_COOLDOWN_MS = 1_000L
        /** Every seat level the watch can set: a seat's heat, or its cooling. */
        private val SEAT_LEVELS = listOf(
            ClimateSeat.DRIVER to SeatClimateKind.HEAT,
            ClimateSeat.DRIVER to SeatClimateKind.COOL,
            ClimateSeat.PASSENGER to SeatClimateKind.HEAT,
            ClimateSeat.PASSENGER to SeatClimateKind.COOL,
            ClimateSeat.REAR to SeatClimateKind.HEAT
        )
        private const val FLASH_LABEL = "Flashing headlights"
        private const val HONK_LABEL = "Honking horn"
        /** Commands that change nothing the car reports: Lucid Cloud taking them is all there is to know. */
        private val COMMANDS_WITHOUT_STATE = setOf(FLASH_LABEL, HONK_LABEL)
        private const val TAG = "LucidVM"
    }

    private val _uiState = MutableStateFlow(GravityWatchUiState())
    val uiState: StateFlow<GravityWatchUiState> = _uiState.asStateFlow()

    // Monotonic on Main. A failed late read must not undo a newer success either.
    private var readNumber = 0L
    private var appliedRead = 0L
    private var selectionGeneration = 0L

    private fun invalidateReads() {
        appliedRead = ++readNumber
        repository.invalidateReads()
        _uiState.update { it.copy(isPolling = false, isLoading = false) }
    }

    private var commandJob: Job? = null

    /**
     * The lock or unlock under way, for as long as it may be sent once more (see
     * [sendLockAgainIfLost]): what was asked for, when, and what the car has done since.
     */
    private class LockSecondTry(
        val target: LockState,
        val label: String,
        val generation: Long,
        /** [GravityWatchUiState.promptEpoch] at the tap: it moves when the watch stops being looked at. */
        val lookedAtEpoch: Int,
        val tappedAtMs: Long
    ) {
        /** When Lucid Cloud accepted the request, or gave no answer to it; null until then. */
        var sentAtMs: Long? = null
        /** The car stopped reporting, or could not be reached, at some read since. */
        var carWentSilent = false
        var waitExtended = false

        /** How long after the tap it may still be sent: an unlock opens the car, and has less. */
        val windowMs: Long
            get() = if (target == LockState.UNLOCKED) UNLOCK_SECOND_TRY_WINDOW_MS else LOCK_SECOND_TRY_WINDOW_MS
    }

    private var lockSecondTry: LockSecondTry? = null
    private var lockSecondTryJob: Job? = null

    /**
     * The second request is on its way to Lucid Cloud. The controls stay held until it has
     * been answered, also when the car shows the wanted state before that (the first request
     * got there late): a request still in flight must not land after a newer command that
     * asks for the opposite.
     */
    private var secondLockRequestUnderWay = false
    private var secondRequestIsUnlock = false
    /** Ends [GravityWatchUiState.isSignalCoolingDown]; see [startSignalCooldown]. */
    private var signalCooldownJob: Job? = null
    private var loginJob: Job? = null
    private var pollingJob: Job? = null
    private var wakeJob: Job? = null
    private val confirmations = CommandConfirmationTimer(viewModelScope, elapsedRealtimeMs)
    /** The read made when a confirmation runs out of time, before "not confirmed" is said. */
    private var deadlineReadJob: Job? = null
    /** Vehicle lists that came back empty in a row although a car was expected. */
    private var emptyListReads = 0
    private var fastPollWindowJob: Job? = null
    private var rateLimitBackoffJob: Job? = null
    private var expectedLockState: LockState? = null
    private var expectedFrunkOpen: Boolean? = null
    private var expectedRearTrunkOpen: Boolean? = null
    /** Other state a sent command should produce (climate, charging), checked against each poll. */
    private var expectedCondition: ExpectedCondition? = null
    private var awaitingPostCommandPoll: Boolean = false

    private val _commandFeedback = MutableSharedFlow<CommandFeedback>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /** One event when a command ends; the UI turns it into a vibration. */
    val commandFeedback: SharedFlow<CommandFeedback> = _commandFeedback.asSharedFlow()

    /** A command error stays on screen until this time ([readableTimeMs]) even if polls succeed. */
    private var errorHeldUntilMs: Long = Long.MIN_VALUE
    /** When the app last stopped being interactive ([elapsedRealtimeMs]); null while it is, and before it first was. */
    private var unreadableSinceMs: Long? = null
    /** The time the app has spent not interactive, up to [unreadableSinceMs]. */
    private var unreadableTotalMs: Long = 0L

    /**
     * [elapsedRealtimeMs] less the time the app was not interactive (screen dimmed or off, app
     * left): it stands still while nobody can read the screen. An error's hold is measured on it,
     * so a message that came up as the wrist went down is still there, for what is left of its
     * hold, when the wearer looks again.
     */
    private fun readableTimeMs(): Long = (unreadableSinceMs ?: elapsedRealtimeMs()) - unreadableTotalMs

    /** Stops or restarts [readableTimeMs] as the app stops or starts being interactive. */
    private fun noteReadable(interactive: Boolean) {
        val since = unreadableSinceMs
        if (interactive && since != null) {
            unreadableTotalMs += (elapsedRealtimeMs() - since).coerceAtLeast(0L)
            unreadableSinceMs = null
        } else if (!interactive && since == null) {
            unreadableSinceMs = elapsedRealtimeMs()
        }
    }
    /** Whether the command being settled failed (so its release is not reported as confirmed). */
    private var settlingCommandFailed: Boolean = false
    private var commandResult = CommandResult.CONFIRMED
    /** When the car's state was last fetched successfully ([elapsedRealtimeMs]). */
    private var lastFetchSuccessAtMs: Long? = null
    private var freshnessJob: Job? = null

    private fun scheduleExpiry() {
        freshnessJob?.cancel()
        val accepted = lastFetchSuccessAtMs ?: return
        if (!_uiState.value.isInteractive || _uiState.value.activeVehicle == null) return
        freshnessJob = viewModelScope.launch {
            delay((TELEMETRY_STALE_AFTER_MS + 1 - (elapsedRealtimeMs() - accepted)).coerceAtLeast(1L))
            markTelemetryStaleIfOld()
        }
    }

    /** When the state of every car on the account (the vehicle list) was last read. */
    private var lastListSuccessAtMs: Long? = null
    /** Polls that failed in a row; spaces the next ones out (see [PollSchedule]). */
    private var consecutivePollFailures: Int = 0
    /** Automatic wake-ups sent since the car was last reachable (see [MAX_AUTO_WAKE_ATTEMPTS]). */
    private var autoWakeAttempts: Int = 0
    /** Watch time of the first of the reports that have kept arriving; see [reportsAreSteady]. */
    private var reportsArrivingSinceMs: Long? = null
    /** Watch time of the read that showed the newest of them. */
    private var newestReportReadAtMs = 0L
    /** The car has been taken for online by its reports, and they are still live. */
    private var reportsProvenSteady = false
    /**
     * When the app came to the screen ([elapsedRealtimeMs]), for [AUTO_WAKE_WINDOW_MS]; null
     * while it is off the screen. A tap on "tap to wake", another car and a sign-in start it
     * anew; a look at a watch that still shows the app does not.
     */
    private var autoWakeWindowStartMs: Long? = null

    /** Tells the wake-up that is under way from one it replaced (see [requestWake]). */
    private var wakeToken: Any? = null
    /**
     * When the wait after the last wake-up is over ([elapsedRealtimeMs]); null while the request
     * itself is being sent, and when there is no wait (see [isWakeHeld]).
     */
    private var wakeHoldUntilMs: Long? = null

    /** Wake-up requests that failed in a row, and when the last one did (see [WAKE_FAILED_RETRY_MS]). */
    private var wakeFailuresInARow: Int = 0
    private var lastWakeFailureAtMs: Long = 0L
    /**
     * Why no wake-up is being sent although [wakeJob] is busy: the last one failed or was
     * refused, and the next has to wait. Shown when the wearer taps the line meanwhile; null
     * while a wake-up is being sent or is on its way to the car.
     */
    private var wakeHoldReason: String? = null
    private var vehicleListJob: Job? = null
    /**
     * Keeps polling at [FAST_POLL_INTERVAL_MS] until a poll satisfies this (or its time cap runs
     * out), after the controls are released: a started charge goes through Preparing first.
     */
    private var fastPollUntil: ((GravityVehicleSnapshot) -> Boolean)? = null
    private var fastPollUntilJob: Job? = null

    /** The command [fastPollUntil] is waiting on; when that command fails there is nothing to wait for. */
    private var fastPollUntilAction: String? = null
    /** Smooths a waking Gravity's placeholder reports; polling stays fast while it settles. */
    private val wakeSettle = WakeSettleTracker()
    private var wakeSettleCapJob: Job? = null
    /** Sends the seat draft once taps settle. */
    /** When the watch stopped being looked at ([elapsedRealtimeMs]); null while it is. */
    private var leftAtMs: Long? = null
    private var seatSendJob: Job? = null
    /** True once the seat draft has been sent; it is then kept until the command settles. */
    private var seatDraftSent: Boolean = false
    /**
     * The car's seat levels when the seat draft was started. A level the draft still has from
     * here is one the wearer did not change, and is not sent (see [sendSeatDraft]).
     */
    private var seatDraftBase: SeatClimateSettings? = null
    /** Set when Max AC / Max Defrost is turned on from the watch; used when turning it off. */

    private val reports = LiveReportTracker(elapsedRealtimeMs)

    /**
     * The watch was seen without a screen lock while signed in (see
     * [LucidVehicleRepository.wasSeenWithoutScreenLock]). Kept here as well as stored, so it
     * holds for this run even where it cannot be stored.
     */
    private var seenWithoutScreenLock = false
    /** When the password was last accepted in this run ([elapsedRealtimeMs]); never stored. */
    private var passwordSignInAtMs: Long? = null

    init {
        beginRestore()
        // For the diagnostic log: what the screen says and holds, each time that changes.
        viewModelScope.launch {
            uiState.map { logScreenState(it) }.distinctUntilChanged().collect { line ->
                if (line != null) AppLog.i(TAG) { line }
            }
        }
    }

    /**
     * One line for the log on what the wearer is shown and may do: the page, whether the watch
     * is looked at, why the controls are held, the message on the status line. Null while no
     * log is kept, so that nothing is put together for nobody.
     */
    private fun logScreenState(state: GravityWatchUiState): String? {
        if (!AppLog.isVerbose || !state.isAuthenticated) return null
        fun flag(on: Boolean) = if (on) "Y" else "N"
        return "screen: page=${state.currentPage.name}" +
            " watched=${if (state.isInteractive) "yes" else if (state.isAmbient) "dimmed" else "no"}" +
            " controls=${state.controlsLockedReason?.let { "held \"$it\"" } ?: "free"}" +
            " hazard=${state.drivingHazardReason?.let { "\"$it\"" } ?: "none"}" +
            " hatchesUnknown=${flag(state.hatchesUnknown)}" +
            " waking=${flag(state.isWakingVehicle)} wakeUnderWay=${flag(state.isWakeRequestUnderWay)}" +
            " reachable=${flag(state.isVehicleReachable)} canTapToWake=${flag(state.canWakeManually)}" +
            " rateLimited=${flag(state.isRateLimited)}" +
            " message=${state.errorMessage?.let { "\"$it\"" } ?: "none"}"
    }

    /** The last car line written, so that polls which bring nothing new write nothing. */
    private var lastCarLine: String? = null

    /**
     * One line for the log on what the car reports, each time it changes: power state (with
     * the raw number, for the ones this app has no name for), lock, frunk, trunk, charge port,
     * doors, gear, and which sections this report carried. No VIN, no car id, no location.
     */
    private fun logCarState(vehicle: GravityVehicleSnapshot, raw: GravityVehicleSnapshot = vehicle) {
        if (!AppLog.isVerbose) return
        fun flag(on: Boolean) = if (on) "Y" else "N"
        val doors = listOf(vehicle.frontLeftDoor, vehicle.frontRightDoor, vehicle.rearLeftDoor, vehicle.rearRightDoor)
            .joinToString("/") { it.name }
        val state = _uiState.value
        val line = "car: model=${vehicle.model.name} power=${vehicle.powerState.name}(${vehicle.powerStateCode})" +
            " lock=${vehicle.lockState.name} frunk=${vehicle.frunkState.name} trunk=${vehicle.rearTrunkState.name}" +
            " port=${vehicle.chargePortState.name}" + (if (raw.chargePortState != vehicle.chargePortState) "(car says ${raw.chargePortState.name})" else "") +
            " doors=$doors gear=${vehicle.gearPosition.name} moving=${flag(vehicle.isInMotion)}" +
            " charge=${vehicle.chargeState.name} soc=${if (vehicle.hasBatteryReading) vehicle.batteryPercent.toInt().toString() else "none"}" +
            " bodySection=${flag(vehicle.hasBodyReading)} batterySection=${flag(vehicle.hasBatteryReading)}" +
            " liveReports=${flag(state.hasLiveReports)} quiet=${flag(state.isCarQuiet)} reportOld=${flag(state.isReportOld)}" +
            " settling=${flag(wakeSettle.isSettling)}"
        if (line == lastCarLine) return
        lastCarLine = line
        val age = wallClockMs?.invoke()?.takeIf { vehicle.lastUpdatedMs > 0L }?.let { (it - vehicle.lastUpdatedMs) / 1000 }
        AppLog.i(TAG) { "$line reportAge=${age?.let { "${it}s" } ?: "unknown"}" }
    }

    /**
     * The car in a few words, for the log lines of a command: what it said of itself when the
     * command was asked for, and when the wait for it ran out. A command that Lucid Cloud
     * accepts and the car does not carry out is told from these.
     */
    private fun carAtAGlance(vehicle: GravityVehicleSnapshot): String {
        val age = wallClockMs?.invoke()?.takeIf { vehicle.lastUpdatedMs > 0L }?.let { (it - vehicle.lastUpdatedMs) / 1000 }
        return "car power=${vehicle.powerState.name}(${vehicle.powerStateCode}) lock=${vehicle.lockState.name}" +
            " bodySection=${if (vehicle.hasBodyReading) "Y" else "N"}" +
            " liveReports=${if (_uiState.value.hasLiveReports) "Y" else "N"}" +
            " quiet=${if (_uiState.value.isCarQuiet) "Y" else "N"}" +
            " settling=${if (wakeSettle.isSettling) "Y" else "N"}" +
            " reportAge=${age?.let { "${it}s" } ?: "unknown"}"
    }

    /** Why the last poll sent no wake-up to a car that is not reachable, so that it is logged once. */
    private var lastNoWakeReason: String? = null

    private fun noteNoAutoWake(reason: String?) {
        if (reason == lastNoWakeReason) return
        lastNoWakeReason = reason
        if (reason != null) AppLog.i(TAG) { "No wake-up sent unasked: $reason" }
    }

    fun retryRestore() {
        if (_uiState.value.restoreUnavailable) beginRestore()
    }

    private fun beginRestore() {
        _uiState.update { it.copy(isRestoringSession = true, restoreUnavailable = false) }
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                restoreExistingSession()
            } catch (_: SecretUnavailableException) {
                _uiState.update { it.copy(restoreUnavailable = true) }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Exception) {
                AppLog.w(TAG) { "Session restore failed: ${err.javaClass.simpleName}" }
                _uiState.update { it.copy(errorMessage = "Could not restore sign-in") }
            } finally {
                _uiState.update { it.copy(isRestoringSession = false) }
            }
        }
    }

    private suspend fun readSessionAtLaunch(): com.droid.lucidgravitywatch.model.LucidSession? {
        repeat(2) { attempt ->
            try {
                return repository.restoreSession()
            } catch (_: SecretUnavailableException) {
                delay(500L shl attempt)
            }
        }
        return repository.restoreSession()
    }

    private suspend fun restoreExistingSession() {
        val session = readSessionAtLaunch()
        val useF = repository.isFahrenheitPreferred()
        val requireLock = repository.isScreenLockRequired()
        seenWithoutScreenLock = seenWithoutScreenLock || repository.wasSeenWithoutScreenLock()
        val wakeOnOpen = repository.isWakeOnOpenEnabled()
        _uiState.update {
            it.copy(privateSurfaces = repository.privateSurfaces(), diagnosticLog = repository.isDiagnosticLogEnabled())
        }
        val useMiles = repository.isMilesPreferred()
        val usePsi = repository.isPsiPreferred()
        if (session == null) {
            _uiState.update {
                it.copy(
                    useFahrenheit = useF,
                    useMiles = useMiles,
                    usePsi = usePsi,
                    requireScreenLock = requireLock,
                    wakeOnOpen = wakeOnOpen
                )
            }
            return
        }
        AppLog.i(TAG) { "Restoring saved session (${session.region})" }
        _uiState.update {
            it.copy(
                isAuthenticated = true,
                isLoading = true,
                selectedRegion = session.region,
                useFahrenheit = useF,
                useMiles = useMiles,
                usePsi = usePsi,
                requireScreenLock = requireLock,
                wakeOnOpen = wakeOnOpen,
                userEmail = session.userEmail,
                userDisplayName = listOf(session.firstName, session.lastName)
                    .filter { part -> part.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { session.userEmail },
                selectedVehicleId = repository.getSelectedVehicleId(),
                isDemoSession = repository.isDemoSession()
            )
        }
        isScreenLockTrusted()
        refreshVehicles()
        // onResume may have arrived while the keystore was still loading.
        if (isPollingPowerStateActive()) startPollingLoop(pollImmediately = false)
    }

    private fun isPollingPowerStateActive(): Boolean =
        _uiState.value.isInteractive || _uiState.value.isAmbient

    /**
     * Updates whether the watch app is in the Interactive power state (on screen, display on) or the
     * Ambient power state (still started, display dimmed).
     * - Entering Interactive polls immediately, then every 3 seconds (every second for 30 seconds
     *   after a command, and while waking the car).
     * - Ambient polls every 30 seconds and hides the interactive-only yellow dot. The car is only
     *   auto-woken while Interactive, so an idle watch never keeps it awake. What the polls bring
     *   is kept, but the screen says "Reading car status…" until the watch is Interactive again
     *   (see [GravityWatchUiState.controlsLockedReason]): Wear OS may run the app only now and
     *   then while the screen is dimmed, so no timer can be trusted to take old state off it.
     * The activity calls [suspendPolling] when it stops, so a backgrounded app never polls.
     */
    fun setInteractivePowerState(interactive: Boolean) {
        val wasInteractive = _uiState.value.isInteractive
        noteReadable(interactive)
        _uiState.update {
            it.copy(
                isInteractive = interactive,
                isAmbient = !interactive,
                isPolling = if (!interactive) false else it.isPolling
            )
        }
        if (interactive && autoWakeWindowStartMs == null) autoWakeWindowStartMs = elapsedRealtimeMs()
        var awayMs: Long? = null
        if (interactive != wasInteractive) {
            AppLog.d(TAG) { "Watch power state -> ${if (interactive) "interactive" else "ambient"}" }
            if (interactive) awayMs = returnHomeAfterAbsence() else noteWatchLeft()
        }

        if (!_uiState.value.isAuthenticated) return

        resumeConfirmation()
        if (interactive && !wasInteractive) {
            isScreenLockTrusted()
            markTelemetryStaleIfOld()
            scheduleExpiry()
            // The user is looking again: try at once. Back after more than a minute, that is a
            // new round of wake-ups (while the app has not been on the screen for longer than
            // AUTO_WAKE_WINDOW_MS). Back sooner, it is the same look: a watch dims every few
            // seconds while its wearer waits for the car, and the wake-ups sent so far count.
            consecutivePollFailures = 0
            if (awayMs == null || awayMs > AUTO_WAKE_NEW_ROUND_AFTER_MS) autoWakeAttempts = 0
            startPollingLoop(pollImmediately = rateLimitBackoffJob?.isActive != true)
        } else if (wasInteractive && !interactive && waitingForPoll) {
            // Replace an already scheduled fast tick without interrupting an in-flight read.
            startPollingLoop(pollImmediately = false)
        } else if (pollingJob?.isActive != true) {
            startPollingLoop(pollImmediately = interactive)
        }
    }

    /** The watch is no longer looked at: open questions close, the time is noted. */
    private fun noteWatchLeft() {
        leftAtMs = elapsedRealtimeMs()
        // A second unlock that has not left the watch yet does not leave it now.
        if (secondLockRequestUnderWay && secondRequestIsUnlock) lockSecondTryJob?.cancel()
        _uiState.update { it.copy(promptEpoch = it.promptEpoch + 1) }
    }

    /**
     * Back after more than [RETURN_HOME_AFTER_MS]: start on the home screen, not on the page that
     * happened to be open (the horn is one tap away there).
     *
     * Returns how long the watch was not looked at; null when it was not noted (the first look).
     */
    private fun returnHomeAfterAbsence(): Long? {
        val leftAt = leftAtMs ?: return null
        leftAtMs = null
        val away = elapsedRealtimeMs() - leftAt
        if (away > STALE_CONFIRMATION_AFTER_MS) {
            // A command from before is not "in progress" any more. Without this the screen would
            // say "Locking doors…" and hold the controls for the rest of the waiting time, hours
            // after the tap: read the car once, then say what became of it.
            confirmations.expirePaused()
        }
        if (away > RETURN_HOME_AFTER_MS && _uiState.value.currentPage != WatchPage.HOME) openPage(WatchPage.HOME)
        return away
    }

    /** Freezes the controls until the next successful fetch when the shown car state is old. */
    private fun markTelemetryStaleIfOld() {
        val lastSuccess = lastFetchSuccessAtMs ?: return
        if (!_uiState.value.hasFreshTelemetry) return
        val ageMs = elapsedRealtimeMs() - lastSuccess
        if (ageMs > TELEMETRY_STALE_AFTER_MS) {
            AppLog.d(TAG) { "Car state is ${ageMs / 1000}s old; holding controls until it is refreshed" }
            _uiState.update { it.copy(hasFreshTelemetry = false) }
        }
    }

    /**
     * Shows a command's error and keeps it up for [COMMAND_ERROR_HOLD_MS] of time in which it can
     * be read (see [readableTimeMs]), with a "failed" vibration when [feedback] is set.
     */
    private fun showCommandError(message: String, feedback: Boolean = true, failsCommand: Boolean = true) {
        errorHeldUntilMs = readableTimeMs() + COMMAND_ERROR_HOLD_MS
        // Not for an error that is no command's (a wake-up): the command under way may still be
        // confirmed, and must then be reported as such.
        if (failsCommand) settlingCommandFailed = true
        _uiState.update { it.copy(errorMessage = message) }
        if (feedback) _commandFeedback.tryEmit(CommandFeedback.FAILED)
    }

    /**
     * Explicitly suspends polling when the app is completely closed or signed out.
     */
    fun suspendPolling() {
        if (_uiState.value.isInteractive) noteWatchLeft()
        autoWakeWindowStartMs = null
        noteReadable(interactive = false)
        freshnessJob?.cancel()
        AppLog.d(TAG) { "Polling suspended" }
        confirmations.pause()
        _uiState.update {
            it.copy(
                isInteractive = false,
                isAmbient = false,
                isPolling = false
            )
        }
        stopPollingLoop()
    }

    private fun hasPendingExpectedChanges(): Boolean =
        expectedLockState != null || expectedFrunkOpen != null || expectedRearTrunkOpen != null ||
            expectedCondition != null

    private fun clearExpectedChanges() {
        expectedLockState = null
        expectedFrunkOpen = null
        expectedRearTrunkOpen = null
        expectedCondition = null
        lockSecondTry = null
        confirmations.clear()
        deadlineReadJob?.cancel()
        deadlineReadJob = null
    }

    private fun resolvePollIntervalMs(): Long = PollSchedule.interval(
        interactive = _uiState.value.isInteractive,
        limited = rateLimitBackoffJob?.isActive == true,
        fast = fastPollWindowJob?.isActive == true || fastPollUntil != null ||
            _uiState.value.isWakingVehicle || wakeSettle.isSettling,
        failures = consecutivePollFailures
    )

    /**
     * Polls every second until a poll satisfies [done], for at most [maxMs]; independent of
     * pending commands, so the controls can be free meanwhile.
     */
    private fun pollFastUntil(maxMs: Long, forAction: String, done: (GravityVehicleSnapshot) -> Boolean) {
        fastPollUntil = done
        fastPollUntilAction = forAction
        fastPollUntilJob?.cancel()
        fastPollUntilJob = viewModelScope.launch {
            delay(maxMs)
            stopFastPollUntil("time cap")
        }
    }

    private fun stopFastPollUntil(reason: String) {
        if (fastPollUntil == null) return
        AppLog.d(TAG) { "Fast polling ended: $reason" }
        fastPollUntil = null
        fastPollUntilAction = null
        fastPollUntilJob?.cancel()
        fastPollUntilJob = null
        _uiState.update { it.copy(currentPollIntervalMs = resolvePollIntervalMs()) }
    }

    /** Polls every second for [FAST_POLL_WINDOW_MS] so a command's effect shows up promptly. */
    private fun activateFastPolling() {
        fastPollWindowJob?.cancel()
        fastPollWindowJob = viewModelScope.launch { delay(FAST_POLL_WINDOW_MS) }
        _uiState.update { it.copy(currentPollIntervalMs = resolvePollIntervalMs()) }
        if (isPollingPowerStateActive() && _uiState.value.isAuthenticated) {
            startPollingLoop(pollImmediately = false)
        }
    }

    /** When the running [rateLimitBackoffJob] ends ([elapsedRealtimeMs]). */
    private var rateLimitedUntilMs = 0L

    /**
     * Starts the pause after a rate-limit answer, or carries on with the one that is running
     * when that lasts longer: Lucid Cloud may have asked for more than the usual minute (see
     * [rateLimitPauseMs]), and a second refusal must not cut that short.
     */
    private fun startRateLimitBackoff(durationMs: Long = RATE_LIMIT_BACKOFF_MS) {
        val now = elapsedRealtimeMs()
        val running = if (rateLimitBackoffJob?.isActive == true) rateLimitedUntilMs - now else 0L
        val pauseMs = maxOf(durationMs, running)
        rateLimitBackoffJob?.cancel()
        AppLog.w(TAG) { "Rate limited by Lucid Cloud; polling every ${RATE_LIMITED_POLL_INTERVAL_MS / 1000}s for ${pauseMs / 1000}s" }
        rateLimitedUntilMs = now + pauseMs
        rateLimitBackoffJob = viewModelScope.launch { delay(pauseMs) }
    }

    /**
     * How long the call that got this rate-limit answer waits: [RATE_LIMIT_BACKOFF_MS], or what
     * Lucid Cloud asks for in the answer when that is longer.
     *
     * Only for the call that was refused. Lucid limits its calls separately (GetUserVehicles at
     * about five a minute, GetVehicleState not at one a second), so a long wait named with a
     * refused vehicle list or a refused wake-up does not slow the reads of the car's state for
     * as long: after those the pause is the usual minute.
     */
    private fun Throwable.rateLimitPauseMs(): Long =
        (this as? LucidApiException)?.pauseMs(RATE_LIMIT_BACKOFF_MS) ?: RATE_LIMIT_BACKOFF_MS

    private var waitingForPoll = false

    private fun startPollingLoop(pollImmediately: Boolean) {
        pollingJob?.cancel()
        waitingForPoll = false
        pollingJob = viewModelScope.launch {
            var isFirstIteration = true
            while (isActive && isPollingPowerStateActive() && _uiState.value.isAuthenticated) {
                if (isFirstIteration && pollImmediately) {
                    isFirstIteration = false
                    performInteractivePoll()
                } else {
                    isFirstIteration = false
                    val delayMs = resolvePollIntervalMs()
                    _uiState.update { it.copy(currentPollIntervalMs = delayMs) }
                    waitingForPoll = true
                    delay(delayMs)
                    waitingForPoll = false
                    if (!isActive || !isPollingPowerStateActive() || !_uiState.value.isAuthenticated) {
                        break
                    }
                    performInteractivePoll()
                }
            }
        }
    }

    private fun stopPollingLoop() {
        pollingJob?.cancel()
        pollingJob = null
        _uiState.update { it.copy(isPolling = false) }
    }

    private suspend fun performInteractivePoll() {
        if (!isPollingPowerStateActive() || !_uiState.value.isAuthenticated) return
        // At startup no car is known until the vehicle list arrives; polling now would fetch the
        // list a second time (GetUserVehicles allows ~5 calls per minute), so wait for it instead.
        // Later, with a car chosen, a poll that starts after the list request and finishes before
        // it would make the list (and the other cars in it) be dropped as out of date.
        val pendingList = vehicleListJob
        if (pendingList?.isActive == true) {
            pendingList.join()
            return
        }
        // With no car chosen (the vehicle selector on a multi-car account) there is nothing to poll,
        // and the list will not change while the user picks. Polling it every few seconds would
        // overrun GetUserVehicles' limit, so the list is only fetched again if the last fetch failed.
        if (_uiState.value.activeVehicle == null && _uiState.value.hasFreshTelemetry) return

        val showYellowDot = _uiState.value.isInteractive
        _uiState.update { it.copy(isPolling = showYellowDot) }
        fetchAndApplyVehicleState(POLL_SOURCE, retriesQuietly = true)
    }

    /**
     * Fetches the active vehicle's state (GetVehicleState) — or the whole vehicle list
     * (GetUserVehicles) when [refreshVehicleList] is set or no vehicle is chosen yet — and applies it
     * as the authoritative state: reconciles pending command expectations, releases frozen controls
     * once the car's state is confirmed, and wakes a sleeping car while the user is looking at the
     * watch. A failed fetch marks the telemetry stale, which keeps the controls frozen.
     *
     * With [retriesQuietly] (the periodic poll), one failed request that looks like a passing
     * fault is not reported: Lucid Cloud drops a request now and then, and the next one a second
     * later normally succeeds. The state on screen is then at most one poll older than usual, and
     * [TELEMETRY_STALE_AFTER_MS] still freezes the controls if no read succeeds in time. A second
     * failure in a row is reported as before.
     */
    private suspend fun fetchAndApplyVehicleState(
        source: String,
        refreshVehicleList: Boolean = false,
        retriesQuietly: Boolean = false
    ): Boolean {
        val ticket = ++readNumber
        val activeVehicle = _uiState.value.activeVehicle
        val readsList = activeVehicle == null || refreshVehicleList
        try {
            // Abandoned after POLL_TIMEOUT_MS: one hung request must not stall the polling loop
            // (and the frozen controls) for as long as the network layer is willing to wait.
            val fetched = withTimeoutOrNull(POLL_TIMEOUT_MS) {
                if (activeVehicle != null && !refreshVehicleList) {
                    // Fields a response leaves out are filled from the car's last report as received,
                    // not from what is displayed (which may be a held port state).
                    val base = wakeSettle.lastRawReport(activeVehicle.vehicleId) ?: activeVehicle
                    val updated = repository.fetchVehicleState(base)
                    _uiState.value.vehicles.replacing(updated)
                } else {
                    repository.fetchVehicles()
                }
            } ?: throw PollTimedOut()
            if (ticket < appliedRead) return false
            if (readsList && fetched.isEmpty()) {
                // One empty list is not proof that the car is gone (the repository and the tile
                // do not take it for one either). Taken at its word it drops the car, cancels a
                // command under way, and leaves nothing to poll until the wearer taps Refresh.
                // A second one in a row is believed: the car may really have left the account.
                val carExpected = _uiState.value.vehicles.isNotEmpty() || repository.getSelectedVehicleId() != null
                if (carExpected && ++emptyListReads < 2) {
                    throw LucidApiException(GrpcStatus.INTERNAL, "Lucid Cloud listed no vehicles")
                }
            } else {
                // A list with cars in it, or the car itself answering, shows the car is there.
                emptyListReads = 0
            }
            appliedRead = ticket
            val selectedId = resolveSelectedVehicleId(fetched)
            // A list refresh can change the active car without opening the selector.
            if (activeVehicle != null && activeVehicle.vehicleId != selectedId) {
                leaveVehicle()
            }
            val rawPolledVehicle = fetched.firstOrNull { it.vehicleId == selectedId }

            if (source == POLL_SOURCE) {
                // Every second or so: counted in the diagnostic log, with how old the car's
                // newest report was at each. A car that is listening keeps that at a few seconds.
                val reportAgeS = rawPolledVehicle?.lastUpdatedMs?.takeIf { it > 0L }
                    ?.let { reported -> wallClockMs?.invoke()?.let { (it - reported) / 1000 } }
                AppLog.routine(TAG, what = "$source completed, report age", value = reportAgeS ?: AppLog.NO_VALUE, unit = "s") {
                    "$source completed"
                }
            } else {
                AppLog.i(TAG) { "$source completed" }
            }
            val polledVehicle = rawPolledVehicle?.let { settleWake(it) }
            val vehicles = fetched.replacing(polledVehicle)
            if (polledVehicle != null) {
                if (!_uiState.value.isCommandPending && !wakeSettle.isSettling) {
                    reconcileExpectedChanges(polledVehicle)
                }
                if (fastPollUntil?.invoke(polledVehicle) == true) {
                    val action = fastPollUntilAction
                    stopFastPollUntil("reached")
                    val charge = polledVehicle.chargeState
                    if (action == START_CHARGE_LABEL && _uiState.value.awaitingVehicleStateLabel == null &&
                        !_uiState.value.isCommandPending && (charge.isFault || !charge.isCablePluggedIn)
                    ) {
                        // "Starting Charge" was confirmed when the car reported a starting stage,
                        // with the "done" vibration. The session then ended in a fault, or the
                        // cable came out: the wearer, who has stopped looking, is told. (While
                        // the command is still waiting, "not confirmed" says it instead.)
                        AppLog.w(TAG) { "Charge did not start: ${charge.displayName}" }
                        showCommandError("$START_CHARGE_LABEL failed: ${charge.displayName}", failsCommand = false)
                    }
                }
            }
            val liveReports = polledVehicle?.let { reports.observe(it.vehicleId, it.lastUpdatedMs) } ?: false
            val reportOld = polledVehicle != null && isReportOld(polledVehicle)
            // Silent: the same test as drivingHazardReason's "No recent report". Whatever the
            // old report says (awake, in gear), the car is woken like one that reported "asleep".
            val silentReport = polledVehicle != null && reportOld && !liveReports
            val quiet = polledVehicle != null && isQuiet(polledVehicle, liveReports)
            val steady = polledVehicle != null && reportsAreSteady(polledVehicle, liveReports)
            // The same test as GravityWatchUiState.isVehicleReachable.
            val reachable = if (polledVehicle?.powerState?.isAwake == true) !quiet else liveReports && steady
            val now = elapsedRealtimeMs()
            lastFetchSuccessAtMs = now
            if (readsList) lastListSuccessAtMs = now
            consecutivePollFailures = 0
            if (reachable && !silentReport) {
                autoWakeAttempts = 0
                wakeFailuresInARow = 0
            }
            // A command's error outlives the polls that follow it (see showCommandError).
            val keepError = readableTimeMs() < errorHeldUntilMs

            _uiState.update {
                it.copy(
                    isLoading = false,
                    isPolling = false,
                    vehicles = vehicles,
                    selectedVehicleId = selectedId,
                    hasFreshTelemetry = true,
                    readAtElapsedMs = lastFetchSuccessAtMs,
                    hasLiveReports = liveReports,
                    isReportOld = reportOld,
                    isCarQuiet = quiet,
                    hasSteadyReports = steady,
                    isWakingVehicle = it.isWakingVehicle && (!reachable || silentReport),
                    isWakeSettling = wakeSettle.isSettling,
                    isRateLimited = false,
                    statusBanner = "Telemetry synced",
                    errorMessage = if (keepError) it.errorMessage else null
                )
            }
            scheduleExpiry()
            if (polledVehicle != null) logCarState(polledVehicle, rawPolledVehicle ?: polledVehicle)
            releaseControlsIfSettled()
            if (polledVehicle != null) {
                sendLockAgainIfLost(polledVehicle, liveReports)
                wakeIfAsleep(polledVehicle)
            }
            return true
        } catch (err: CancellationException) {
            if (ticket == readNumber) _uiState.update { it.copy(isPolling = false) }
            throw err
        } catch (_: com.droid.lucidgravitywatch.repository.SupersededRead) {
            AppLog.i(TAG) { "$source dropped: overtaken by a newer read, or an older report than the last" }
            markTelemetryStaleIfOld()
            if (ticket == readNumber) _uiState.update { it.copy(isPolling = false, isLoading = false) }
            return false
        } catch (err: LucidSessionExpiredException) {
            if (ticket < appliedRead) return false
            handleSessionExpired(source)
            return false
        } catch (err: Throwable) {
            if (ticket < appliedRead) return false
            appliedRead = ticket
            AppLog.w(TAG) {
                "$source failed: ${err.javaClass.simpleName}" +
                    ((err as? LucidApiException)?.let { " grpc=${it.grpcStatus} http=${it.httpStatus ?: "-"}" } ?: "")
            }
            consecutivePollFailures++
            val rateLimited = err.isRateLimit()
            if (rateLimited) {
                // The read of the car's state is what this pause slows down: it follows a wait
                // Lucid Cloud names for that read. A refused vehicle list waits by itself (the
                // repository holds it back) and costs the state reads the usual minute.
                startRateLimitBackoff(if (readsList) RATE_LIMIT_BACKOFF_MS else err.rateLimitPauseMs())
            }
            if (retriesQuietly && consecutivePollFailures == 1 && err.isPassingFault()) {
                // Tried again in a second (see PollSchedule); the wearer is told if that fails too.
                _uiState.update { it.copy(isLoading = false, isPolling = false) }
                return false
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isPolling = false,
                    hasFreshTelemetry = false,
                    isRateLimited = rateLimited,
                    // A command's error that is still being held (see showCommandError) stays:
                    // it says what became of a tap, and a failed read a second later took it
                    // off the screen before it could be read.
                    errorMessage = it.errorMessage?.takeIf { readableTimeMs() < errorHeldUntilMs }
                        ?: userFacingError(err)
                )
            }
            return false
        }
    }

    private fun Throwable.isRateLimit(): Boolean =
        this is LucidApiException && grpcStatus == GRPC_RESOURCE_EXHAUSTED

    /**
     * A failure that asking again may well cure: the network, or Lucid Cloud being briefly
     * unable to answer. Not a refusal (not permitted, not found, rate limited), which the next
     * request would only meet again.
     */
    private fun Throwable.isPassingFault(): Boolean = when (this) {
        // Ten seconds without an answer have already kept the wearer waiting: say so.
        is PollTimedOut -> false
        is LucidApiException -> grpcStatus == GrpcStatus.UNAVAILABLE ||
            grpcStatus == GrpcStatus.DEADLINE_EXCEEDED ||
            grpcStatus == GrpcStatus.INTERNAL ||
            grpcStatus == GrpcStatus.UNKNOWN
        is IOException -> true
        else -> false
    }

    /**
     * Whether a command that failed with this error may have reached Lucid Cloud all the same:
     * no answer came back (a timeout, a dropped connection), Lucid gave up waiting for the car, or
     * what came back says nothing about the command's fate: a gateway error (HTTP 5xx) in front
     * of the service, a reply cut short, UNAVAILABLE, UNKNOWN. An answer that refuses the command
     * (not permitted, not found, rate limited, bad request), and a request that never left the
     * watch, are plain failures.
     */
    private fun Throwable.mayHaveBeenSent(): Boolean = when (this) {
        // Given up on the watch before its bytes went out.
        is CommandNotSentException -> false
        // CANCELLED, ABORTED and DATA_LOSS say the call ended, not what became of the command.
        is LucidApiException -> grpcStatus == GrpcStatus.DEADLINE_EXCEEDED ||
            grpcStatus == GrpcStatus.UNAVAILABLE ||
            grpcStatus == GrpcStatus.UNKNOWN ||
            grpcStatus == GrpcStatus.INTERNAL ||
            grpcStatus == GRPC_CANCELLED || grpcStatus == GRPC_ABORTED || grpcStatus == GRPC_DATA_LOSS ||
            httpStatus?.let { it in 500..599 } == true
        is UnknownHostException, is ConnectException -> false
        is SSLHandshakeException, is SSLPeerUnverifiedException -> false
        is IOException -> true
        else -> false
    }

    /** Short error text that fits the watch's status line; the full error is in the log. */
    private fun userFacingError(err: Throwable): String = when (err) {
        is LucidApiException -> when (err.grpcStatus) {
            GRPC_RESOURCE_EXHAUSTED -> RATE_LIMITED_TEXT
            GrpcStatus.UNAUTHENTICATED -> "Sign-in expired"
            GrpcStatus.UNAVAILABLE -> "Lucid cloud unavailable"
            GrpcStatus.DEADLINE_EXCEEDED -> "Cloud timed out"
            GrpcStatus.PERMISSION_DENIED -> "Not permitted"
            GrpcStatus.NOT_FOUND -> "Vehicle not found"
            GrpcStatus.INTERNAL -> "Bad reply from cloud"
            GrpcStatus.UNIMPLEMENTED -> "Not supported by cloud"
            else -> err.httpStatus?.let { "Cloud error HTTP $it" } ?: "Cloud error ${err.grpcStatus}"
        }
        is CommandNotSentException -> NOT_SENT_IN_TIME_MESSAGE
        is UnknownHostException, is ConnectException -> "No internet"
        is InterruptedIOException -> "Network timed out" // includes SocketTimeoutException
        is IOException -> "Network error"
        else -> "Error: ${err.javaClass.simpleName}"
    }

    /**
     * The saved vehicle choice if it is still on the account, or the only vehicle when there is
     * just one. Null means the user has to pick a vehicle in the selector.
     */
    private fun resolveSelectedVehicleId(vehicles: List<GravityVehicleSnapshot>): String? {
        val saved = _uiState.value.selectedVehicleId ?: repository.getSelectedVehicleId()
        return saved?.takeIf { id -> vehicles.any { it.vehicleId == id } }
            ?: vehicles.singleOrNull()?.vehicleId
    }

    /** Forgets wake settling; [WakeSettleTracker] also starts over by itself when the car changes. */
    private fun resetWakeSettle() {
        wakeSettle.reset()
        wakeSettleCapJob?.cancel()
        wakeSettleCapJob = null
    }

    /**
     * Runs [raw] through [wakeSettle] and returns what to display. While a waking Gravity settles,
     * polling stays at [FAST_POLL_INTERVAL_MS], for at most [WAKE_SETTLE_MAX_MS].
     */
    private fun settleWake(raw: GravityVehicleSnapshot): GravityVehicleSnapshot {
        val wasSettling = wakeSettle.isSettling
        val result = wakeSettle.apply(raw)
        result.event?.let { AppLog.i(TAG) { it } }
        if (wakeSettle.isSettling && !wasSettling) {
            wakeSettleCapJob?.cancel()
            wakeSettleCapJob = viewModelScope.launch {
                delay(WAKE_SETTLE_MAX_MS)
                if (wakeSettle.isSettling) {
                    AppLog.i(TAG) { "Vehicle still settling after ${WAKE_SETTLE_MAX_MS / 1000}s; showing reports as received" }
                    wakeSettle.endSettling()
                    _uiState.update { it.copy(isWakeSettling = false, currentPollIntervalMs = resolvePollIntervalMs()) }
                }
            }
        } else if (!wakeSettle.isSettling) {
            wakeSettleCapJob?.cancel()
            wakeSettleCapJob = null
        }
        return result.shown
    }

    private fun List<GravityVehicleSnapshot>.replacing(vehicle: GravityVehicleSnapshot?): List<GravityVehicleSnapshot> {
        if (vehicle == null) return this
        val index = indexOfFirst { it.vehicleId == vehicle.vehicleId }
        if (index < 0 || this[index] === vehicle) return this
        return toMutableList().apply { this[index] = vehicle }
    }

    private fun reconcileExpectedChanges(polledVehicle: GravityVehicleSnapshot) {
        // A report without the body section shows the lock and the doors as they were in an
        // earlier report: that is no word from the car about them, and confirms nothing.
        val body = polledVehicle.hasBodyReading
        if (body && expectedLockState != null && polledVehicle.lockState == expectedLockState) {
            AppLog.i(TAG) { "Confirmed by car: doors ${polledVehicle.lockState.displayName}" }
            // Locked with a door, the frunk or the trunk open is not a car that is shut. The
            // wearer is about to walk away on "locked": name what is open, with the vibration
            // that asks for a look, in place of a plain success. The command itself is confirmed.
            if (expectedLockState == LockState.LOCKED) polledVehicle.openClosuresText?.let { showCommandError(it) }
            expectedLockState = null
        }
        if (body && expectedFrunkOpen?.let { polledVehicle.frunkState.confirms(open = it) } == true) {
            AppLog.i(TAG) { "Confirmed by car: frunk ${polledVehicle.frunkState.displayName}" }
            expectedFrunkOpen = null
        }
        if (body && expectedRearTrunkOpen?.let { polledVehicle.rearTrunkState.confirms(open = it) } == true) {
            AppLog.i(TAG) { "Confirmed by car: trunk ${polledVehicle.rearTrunkState.displayName}" }
            expectedRearTrunkOpen = null
        }
        val condition = expectedCondition
        if (condition != null && condition.isMet(polledVehicle)) {
            AppLog.i(TAG) { "Confirmed by car: ${condition.description}" }
            expectedCondition = null
        }
        if (!hasPendingExpectedChanges()) {
            confirmations.clear()
        }
    }

    /** Unfreezes the controls once no command is in flight or awaiting confirmation from the car. */
    private fun releaseControlsIfSettled() {
        val state = _uiState.value
        if (state.awaitingVehicleStateLabel == null) return
        if (state.isCommandPending || awaitingPostCommandPoll || hasPendingExpectedChanges()) return
        if (secondLockRequestUnderWay) return
        AppLog.i(TAG) { "\"${state.awaitingVehicleStateLabel}\" settled; controls released" }
        val outcome = CommandOutcome(state.awaitingVehicleStateLabel, commandResult)
        _uiState.update {
            it.copy(awaitingVehicleStateLabel = null, recentCommands = listOf(outcome) + it.recentCommands.take(4))
        }
        // The "done" vibration is the car's word: it goes with a state the car reported. A command
        // Lucid Cloud merely accepted gets none, unless there is no state to wait for.
        val done = commandResult == CommandResult.CONFIRMED ||
            (commandResult == CommandResult.ACCEPTED && state.awaitingVehicleStateLabel in COMMANDS_WITHOUT_STATE)
        if (!settlingCommandFailed && done) _commandFeedback.tryEmit(CommandFeedback.CONFIRMED)
        if (seatDraftSent) discardSeatDraft()
    }

    private fun wakeIfAsleep(vehicle: GravityVehicleSnapshot) {
        val silentReport = _uiState.value.isReportOld && !_uiState.value.hasLiveReports
        if (vehicle.powerState.isAwake && _uiState.value.isCarQuiet && !silentReport) {
            val tooEarly = quietWakeHeldBack(vehicle)
            if (tooEarly != null) {
                // The controls are held and the line can be tapped to wake it meanwhile.
                noteNoAutoWake(tooEarly)
                if (_uiState.value.isWakingVehicle && !isWakeHeld()) {
                    _uiState.update { it.copy(isWakingVehicle = false) }
                }
                return
            }
            // Woken like a car that reports "asleep": what follows holds for this one too.
        } else if ((vehicle.powerState.isAwake && !silentReport) ||
            (_uiState.value.hasLiveReports && _uiState.value.hasSteadyReports)
        ) {
            noteNoAutoWake(null)
            return
        }
        if (vehicle.powerState.isUpdating || isTooLowToWakeUnasked(vehicle)) {
            noteNoAutoWake(if (vehicle.powerState.isUpdating) "the car is installing software" else "battery nearly empty")
            // The car is installing software (also when that is what an old report says: a car
            // being flashed sends nothing for a while), or its battery is nearly empty: leave it
            // alone. The user can still tap to wake it, and a wake-up they asked for keeps its
            // "Waking car…" until that attempt is over.
            if (_uiState.value.isWakingVehicle && !isWakeHeld()) {
                _uiState.update { it.copy(isWakingVehicle = false) }
            }
            return
        }
        if (_uiState.value.awaitingVehicleStateLabel != null) {
            // The screen is kept on while a command waits for the car, so "interactive" does
            // not say that anyone is looking. Left to its own timeout the watch had dimmed by
            // the time a wake-up was due, and none was sent: none is sent now.
            noteNoAutoWake("a command is waiting for the car")
            return
        }
        if (!_uiState.value.isInteractive) {
            noteNoAutoWake("the watch is not being looked at")
            return
        }
        if (isWakeHeld()) {
            noteNoAutoWake("one was sent, or failed, a moment ago")
            return
        }
        if (rateLimitBackoffJob?.isActive == true) {
            // Lucid Cloud asked for fewer requests. The allowance belongs to the account, and the
            // phone app draws on it too: no wake-up is sent unasked until the pause is over.
            noteNoAutoWake("pause after a rate limit")
            return
        }
        if (!mayAutoWake()) {
            noteNoAutoWake(
                when {
                    !_uiState.value.wakeOnOpen -> "\"Wake car on open\" is off"
                    autoWakeAttempts >= MAX_AUTO_WAKE_ATTEMPTS -> "$MAX_AUTO_WAKE_ATTEMPTS sent already, the car did not answer"
                    else -> "the app has been open for more than ${AUTO_WAKE_WINDOW_MS / 60_000} minutes"
                }
            )
            // Not waking (any more): show "Car asleep", which the user can tap to wake.
            if (_uiState.value.isWakingVehicle) _uiState.update { it.copy(isWakingVehicle = false) }
            return
        }
        autoWakeAttempts++
        noteNoAutoWake(null)
        AppLog.i(TAG) { "Wake-up $autoWakeAttempts of $MAX_AUTO_WAKE_ATTEMPTS sent unasked" }
        requestWake(vehicle, automatic = true)
    }

    /**
     * Why a car whose last report says "awake", and that has stopped reporting for less than
     * [REPORT_SILENT_AFTER_MS], is not sent a wake-up unasked yet; null when it may be.
     *
     * - Its reports stopped less than [REPORT_QUIET_WAKE_AFTER_MS] ago by the watch's clock.
     * - The watch has not itself watched the newest report stay the newest for
     *   [LIVE_REPORT_MAX_SPACING_MS], the longest an online car leaves between two. A watch
     *   whose clock runs ahead sees every report as old; without this it would wake a car that
     *   is reporting, each time the app is opened.
     * - The last report says the car is being driven. A car on the road that has lost its
     *   signal is not reached by a wake-up either; after [REPORT_SILENT_AFTER_MS] it is taken
     *   for parked and asleep, as before.
     */
    private fun quietWakeHeldBack(vehicle: GravityVehicleSnapshot): String? {
        val ageMs = wallClockMs?.invoke()?.let { it - vehicle.lastUpdatedMs }
        return when {
            vehicle.isInMotion -> "its last report says it is being driven"
            ageMs == null || ageMs <= REPORT_QUIET_WAKE_AFTER_MS ->
                "its reports stopped less than ${REPORT_QUIET_WAKE_AFTER_MS / 1000}s ago"
            reports.unchangedForMs() < LIVE_REPORT_MAX_SPACING_MS -> "its newest report was first read a moment ago"
            else -> null
        }
    }

    /**
     * Whether the reports of [vehicle] are those of a car that is online, although it may
     * report a sleep state (see [GravityWatchUiState.hasSteadyReports]). Asked right after a
     * read, which is when the watch sees a new report.
     *
     * - A car that reports an awake state, or that is plugged in, is believed as soon as its
     *   reports are live, as before.
     * - Any other is believed when its reports have kept arriving for
     *   [STEADY_REPORTS_AFTER_MS], counted on the watch's clock from the read that showed the
     *   first of them to the read that showed the newest. A read that finds none arrived for
     *   [REPORT_QUIET_AFTER_MS] ends the count, and the next report begins a new one.
     * - A car that is believed stays so until its reports are no longer live, as before.
     *
     * So a car that says "asleep", is not plugged in and sends reports for a few seconds is
     * treated as the sleeping car it says it is: "Waking car…" stays, the controls stay held,
     * the wake-ups sent so far count, and the next one goes out when it is due. It is sent
     * nothing that a sleeping car is not sent. A car of that kind which really is online has
     * its controls after twenty seconds, which is before a second wake-up would go out.
     */
    private fun reportsAreSteady(vehicle: GravityVehicleSnapshot, liveReports: Boolean): Boolean {
        val now = elapsedRealtimeMs()
        if (reports.advancedAtLastRead) {
            // Reads that were far apart (the app was left meanwhile) say nothing of the time
            // between them.
            if (reportsArrivingSinceMs == null || now - newestReportReadAtMs > LIVE_REPORT_STALE_AFTER_MS) {
                reportsArrivingSinceMs = now
            }
            newestReportReadAtMs = now
        } else if (!reports.advancedWithin(REPORT_QUIET_AFTER_MS)) {
            reportsArrivingSinceMs = null
        }
        if (!liveReports) {
            reportsProvenSteady = false
            return false
        }
        if (reportsProvenSteady) return true
        val saysOnline = vehicle.powerState.isAwake ||
            vehicle.powerState == PowerState.SLEEP_CHARGE || vehicle.chargeState.isCablePluggedIn
        val keptArrivingMs = reportsArrivingSinceMs?.let { newestReportReadAtMs - it } ?: 0L
        if (saysOnline) {
            reportsProvenSteady = true
        } else if (keptArrivingMs >= STEADY_REPORTS_AFTER_MS) {
            AppLog.i(TAG) {
                "Car says ${vehicle.powerState.displayName} and has kept reporting for " +
                    "${keptArrivingMs / 1000}s: taken for online"
            }
            reportsProvenSteady = true
        } else if (!_uiState.value.hasLiveReports) {
            // Said once, when the reports begin.
            AppLog.i(TAG) {
                "Car says ${vehicle.powerState.displayName} and is not plugged in: its reports count " +
                    "when they have kept arriving for ${STEADY_REPORTS_AFTER_MS / 1000}s"
            }
        }
        return reportsProvenSteady
    }

    private fun mayAutoWake(): Boolean =
        _uiState.value.wakeOnOpen && autoWakeAttempts < MAX_AUTO_WAKE_ATTEMPTS &&
            autoWakeWindowStartMs?.let { elapsedRealtimeMs() - it < AUTO_WAKE_WINDOW_MS } == true

    /** Something the wearer did (a tap to wake, another car, a sign-in) starts the window anew. */
    private fun restartAutoWakeWindow() {
        autoWakeWindowStartMs = elapsedRealtimeMs()
    }

    /**
     * The car's last report shows its drive battery nearly empty, and the car is not charging.
     * Such a car is not woken unasked: awake it draws on that battery, and a car that is left
     * empty for long can no longer be woken by anything. Opening the app to see how much is left
     * must not be what uses it up. A wake-up the wearer asks for, by a tap on the line or with a
     * command, is still sent.
     *
     * Only a level this report itself carries counts: one kept from an earlier report, or the
     * zero that stands for "no reading yet", says nothing about now.
     */
    private fun isTooLowToWakeUnasked(vehicle: GravityVehicleSnapshot): Boolean = isBatteryNearlyEmpty(vehicle)

    /**
     * Lucid Cloud answered the wake-up, and the answer is no: not permitted, no such car, not
     * supported, not valid. The same request a few seconds later gets the same answer.
     */
    private fun Throwable.isRefusal(): Boolean = this is LucidApiException && (
        grpcStatus == GrpcStatus.PERMISSION_DENIED || grpcStatus == GrpcStatus.NOT_FOUND ||
            grpcStatus == GrpcStatus.UNIMPLEMENTED || grpcStatus == GRPC_INVALID_ARGUMENT ||
            grpcStatus == GRPC_FAILED_PRECONDITION
        )

    /**
     * Sends WakeupVehicle and holds [wakeJob] open so that polls don't re-send it on every fetch:
     * for [WAKE_RETRY_INTERVAL_MS] after a wake-up Lucid Cloud accepted (polls then run on the
     * fast interval until the car reports awake), and after one that failed for as long as it
     * takes until asking again makes sense (see the failure branches).
     *
     * "Waking car…" is shown while a wake-up is being sent, is on its way to the car, or is about
     * to be sent again. It is taken down for one that was refused or keeps failing: nothing is
     * waking the car then, and a wearer who reads that something is walks away from a car that
     * stays asleep. The line is a button again, and a tap during the wait is told why it has to
     * wait (see [wakeVehicle]).
     *
     * The hold is counted on the watch's real time (see [isWakeHeld]): a watch that dims
     * during a wake must not keep the line on "Waking car…", and refuse a tap on it, for minutes
     * after the wake-up was given up.
     *
     * [automatic] marks a wake-up nobody asked for (see [wakeIfAsleep]). With [record] set, what
     * became of the request is listed under "Recent" on the Details page, where it was asked for.
     */
    private fun requestWake(vehicle: GravityVehicleSnapshot, automatic: Boolean = false, record: Boolean = false) {
        val reachableWhenSent = _uiState.value.isVehicleReachable
        wakeHoldReason = null
        wakeHoldUntilMs = null
        val token = Any()
        wakeToken = token
        _uiState.update { it.copy(isWakingVehicle = true, isWakeRequestUnderWay = true) }
        fun recordWake(result: CommandResult) {
            if (!record) return
            _uiState.update {
                it.copy(recentCommands = listOf(CommandOutcome(WAKE_LABEL, result)) + it.recentCommands.take(4))
            }
        }
        wakeJob = viewModelScope.launch {
            AppLog.i(TAG) { "Car is ${vehicle.powerState.displayName}; sending WakeupVehicle" }
            var holdMs = WAKE_RETRY_INTERVAL_MS
            try {
                repository.wakeVehicle(vehicle)
                wakeFailuresInARow = 0
                recordWake(CommandResult.ACCEPTED)
            } catch (err: CancellationException) {
                throw err
            } catch (err: LucidSessionExpiredException) {
                handleSessionExpired("wake")
                return@launch
            } catch (held: WakeHeldBackException) {
                // Not sent: the repository, which outlives this screen, keeps the pace of
                // wake-ups for the whole app (the app was closed and opened again, or a command
                // took a wake-up with it a moment ago).
                AppLog.i(TAG) { "WakeupVehicle held back for ${held.waitMs / 1000}s" }
                holdMs = held.waitMs
                if (held.refusedByLucid) {
                    // The pause after a rate limit is still running. No attempt was made.
                    if (automatic) autoWakeAttempts = (autoWakeAttempts - 1).coerceAtLeast(0)
                    val message = "Wake failed: $RATE_LIMITED_TEXT"
                    showCommandError(message, feedback = false, failsCommand = false)
                    wakeHoldReason = message
                    // A pause that is already running here is left as it is: it is the longer one.
                    if (rateLimitBackoffJob?.isActive != true) {
                        startRateLimitBackoff(minOf(held.waitMs, RATE_LIMIT_BACKOFF_MS))
                        if (waitingForPoll && pollingJob?.isActive == true) startPollingLoop(pollImmediately = false)
                    }
                    _uiState.update { it.copy(isWakingVehicle = false, isWakeRequestUnderWay = false) }
                    recordWake(CommandResult.FAILED)
                }
                // Otherwise a wake-up Lucid Cloud accepted is on its way: that is the one waited for.
            } catch (err: Throwable) {
                AppLog.w(TAG) { "WakeupVehicle failed: ${err.javaClass.simpleName}" }
                recordWake(CommandResult.FAILED)
                val message = "Wake failed: ${userFacingError(err)}"
                // A request can fail long after it was sent (the call timeout is 25 s). When the
                // car has turned out to be reachable meanwhile there is nothing to report.
                if (reachableWhenSent || !_uiState.value.isVehicleReachable) {
                    showCommandError(message, feedback = false, failsCommand = false)
                }
                if (err.isRateLimit()) {
                    // Refused for asking too often: asking again in five seconds is the one thing
                    // not to do. No wake-up is sent for as long as Lucid Cloud asks (a minute
                    // when it names no wait): not by itself (see wakeIfAsleep) and not for a tap
                    // on the line, which is told so. The repository holds the same pause for a
                    // screen that is closed and opened again meanwhile. Polling slows down for
                    // the usual minute, as after any rate limit, and no longer: the wait is for
                    // wake-ups, and the reads of the car's state are not what was refused.
                    holdMs = err.rateLimitPauseMs()
                    wakeHoldReason = message
                    startRateLimitBackoff()
                    if (waitingForPoll && pollingJob?.isActive == true) startPollingLoop(pollImmediately = false)
                    _uiState.update { it.copy(isWakingVehicle = false, isWakeRequestUnderWay = false) }
                } else {
                    val now = elapsedRealtimeMs()
                    if (now - lastWakeFailureAtMs > WAKE_FAILURE_MEMORY_MS) wakeFailuresInARow = 0
                    lastWakeFailureAtMs = now
                    wakeFailuresInARow++
                    when {
                        err.isRefusal() -> {
                            // Lucid's answer is no: no further wake-up is sent unasked.
                            autoWakeAttempts = MAX_AUTO_WAKE_ATTEMPTS
                            wakeHoldReason = message
                            _uiState.update { it.copy(isWakingVehicle = false, isWakeRequestUnderWay = false) }
                        }
                        // The car was not asked to wake: do not sit out a wake that is not coming.
                        wakeFailuresInARow == 1 -> holdMs = WAKE_FAILED_RETRY_MS
                        // It keeps failing: the next one waits as long as after a wake-up sent.
                        else -> {
                            wakeHoldReason = message
                            _uiState.update { it.copy(isWakingVehicle = false, isWakeRequestUnderWay = false) }
                        }
                    }
                }
            }
            wakeHoldUntilMs = elapsedRealtimeMs() + holdMs
            delay(holdMs)
            endWakeHold()
        }.also { job ->
            // Over, however it ended (also cancelled with the car or the sign-in), unless a
            // newer wake-up has taken its place.
            job.invokeOnCompletion {
                if (wakeToken === token) _uiState.update { it.copy(isWakeRequestUnderWay = false) }
            }
        }
    }

    /** The wait after a wake-up is over: what [requestWake] held back may go on. */
    private fun endWakeHold() {
        wakeHoldUntilMs = null
        wakeHoldReason = null
        // Still asleep (or silent with an old report) and no further automatic attempt will
        // follow: stop saying "Waking car…" (and polling every second for it).
        val stillNeedsWake = !_uiState.value.isVehicleReachable ||
            _uiState.value.drivingHazardReason == NO_RECENT_REPORT_MESSAGE
        if (stillNeedsWake && !mayAutoWake()) {
            AppLog.i(TAG) { "Car did not wake; waiting for the user to ask again" }
            _uiState.update { it.copy(isWakingVehicle = false) }
        }
    }

    /**
     * A wake-up is being sent, or the wait after the last one is still running: no other is
     * sent meanwhile.
     *
     * The wait is [wakeJob]'s `delay`, and that counts only while the watch's processor runs.
     * A watch with a dimmed screen lets it sleep: in a log of 2027-01-01 the 30 s after a
     * wake-up took 86 s, in which three looks at the watch sent nothing and the line could not
     * be tapped. So whoever asks is also told by the watch's real-time clock
     * ([wakeHoldUntilMs]), and a wait that is over by that clock is ended here. It never ends
     * early, and the repository keeps its own 30 s between two wake-ups to a car, on the same
     * clock, whatever is asked of it.
     */
    private fun isWakeHeld(): Boolean {
        val job = wakeJob
        if (job?.isActive != true) return false
        val until = wakeHoldUntilMs
        if (until == null || elapsedRealtimeMs() < until) return true
        AppLog.i(TAG) { "The wait after the last wake-up is over by the clock" }
        job.cancel()
        endWakeHold()
        _uiState.update { it.copy(isWakeRequestUnderWay = false) }
        return false
    }

    fun selectRegion(region: LucidRegion) {
        _uiState.update { it.copy(selectedRegion = region, errorMessage = null) }
    }

    /** Shows [page]; [WatchPage.HOME] returns to the dashboard. */
    fun openPage(page: WatchPage) {
        if (page != _uiState.value.currentPage && seatSendJob != null) {
            // Seat taps not sent yet are given up with the page: leaving is the way to take back
            // a tap that was not meant.
            AppLog.i(TAG) { "Leaving the page: unsent seat changes dropped" }
            discardSeatDraft()
        }
        _uiState.update { it.copy(currentPage = page) }
    }

    fun toggleTemperatureUnit() {
        val next = !_uiState.value.useFahrenheit
        repository.setFahrenheitPreferred(next)
        _uiState.update { it.copy(useFahrenheit = next) }
    }

    /** Switches distances between miles and kilometres. */
    fun toggleDistanceUnit() {
        val next = !_uiState.value.useMiles
        repository.setMilesPreferred(next)
        _uiState.update { it.copy(useMiles = next) }
    }

    /** Switches tire pressure between PSI and Bar. */
    fun togglePressureUnit() {
        val next = !_uiState.value.usePsi
        repository.setPsiPreferred(next)
        _uiState.update { it.copy(usePsi = next) }
    }

    /** Turns privacy mode (nothing about the car on the tile or the complication) on or off. */
    fun togglePrivacy() {
        val enabled = !_uiState.value.privateSurfaces
        repository.setPrivateSurfaces(enabled)
        _uiState.update { it.copy(privateSurfaces = enabled) }
    }

    /** Turns waking a sleeping car when the app is opened on or off. */
    fun toggleWakeOnOpen() {
        val next = !_uiState.value.wakeOnOpen
        repository.setWakeOnOpenEnabled(next)
        _uiState.update { it.copy(wakeOnOpen = next) }
    }

    /**
     * Switches the diagnostic log on or off (see DiagnosticLog). It only records what the app
     * does and what the car reports; nothing more is asked of Lucid Cloud or the car for it.
     */
    fun toggleDiagnosticLog() {
        val next = !_uiState.value.diagnosticLog
        repository.setDiagnosticLogEnabled(next)
        _uiState.update { it.copy(diagnosticLog = next) }
        if (next) {
            // What the log would have shown so far: the car as it is now. (The screen's line
            // follows by itself: see init.)
            lastCarLine = null
            lastNoWakeReason = null
            _uiState.value.activeVehicle?.let { logCarState(it) }
        }
    }

    /**
     * Turns the watch screen lock requirement for opening commands on or off. Turning it on is
     * always possible. Turning it off is the owner's choice alone: it needs a screen lock that is
     * trusted (see [isScreenLockTrusted]), or the password to have been entered within the last
     * [LOCK_SETTING_AFTER_SIGN_IN_MS]. Whoever picks up a watch that has no lock cannot switch
     * the protection off, and neither can they by setting a PIN of their own.
     */
    fun toggleScreenLockRequired() {
        val next = !_uiState.value.requireScreenLock
        if (!next && !isScreenLockTrusted() && !signedInWithPasswordRecently()) {
            AppLog.i(TAG) { "Screen lock requirement stays on: no trusted screen lock, no recent sign-in" }
            showCommandError(LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE, failsCommand = false)
            return
        }
        repository.setScreenLockRequired(next)
        _uiState.update { it.copy(requireScreenLock = next) }
    }

    private fun signedInWithPasswordRecently(): Boolean {
        val signedInAt = passwordSignInAtMs ?: return false
        return elapsedRealtimeMs() - signedInAt in 0L until LOCK_SETTING_AFTER_SIGN_IN_MS
    }

    /**
     * Whether the watch has a screen lock that can be taken as the owner's: it has one now, and
     * it was not seen without one since the password was last entered. A signed-in watch seen
     * without a lock is remembered (and stored), so a PIN set afterwards by whoever holds the
     * watch does not count until the owner signs in again. A broken [lockCanary] says the same
     * of a lock that was taken off and replaced while nothing of the app was looking.
     */
    private fun isScreenLockTrusted(): Boolean {
        val secure = isDeviceSecure()
        // The tile and the complication look too, while this screen is closed, and store what
        // they find (see ScreenLockCheck).
        if (!seenWithoutScreenLock && repository.wasSeenWithoutScreenLock()) {
            AppLog.i(TAG) { "The watch was seen without a screen lock" }
            seenWithoutScreenLock = true
        }
        if (!secure && !seenWithoutScreenLock && _uiState.value.isAuthenticated) {
            AppLog.i(TAG) { "The watch has no screen lock" }
            seenWithoutScreenLock = true
            repository.setSeenWithoutScreenLock(true)
            lockCanary.disarm()
        }
        // Asked only where the answer would otherwise be "trusted". Intact or unavailable, the
        // canary changes nothing.
        if (secure && !seenWithoutScreenLock && _uiState.value.isAuthenticated &&
            lockCanary.state() == LockCanary.State.BROKEN
        ) {
            AppLog.i(TAG) { "The watch's screen lock was taken off since the last sign-in" }
            seenWithoutScreenLock = true
            repository.setSeenWithoutScreenLock(true)
            // It has done its work; the next sign-in with the password sets up a new one.
            lockCanary.disarm()
        }
        return secure && !seenWithoutScreenLock
    }

    /**
     * Whether a command that opens the car up may be sent: with [GravityWatchUiState.requireScreenLock]
     * on, only from a watch that has a trusted screen lock (see [isScreenLockTrusted]), so a
     * watch someone else picks up (it locks when taken off the wrist) can't open the car. Shows
     * why when it may not.
     */
    private fun mayOpenCar(action: String): Boolean {
        val trusted = isScreenLockTrusted()
        if (!_uiState.value.requireScreenLock || trusted) return true
        if (isDeviceSecure()) {
            AppLog.i(TAG) { "Ignoring \"$action\": the watch had no screen lock since the last sign-in" }
            showCommandError(SCREEN_LOCK_NOT_TRUSTED_MESSAGE)
        } else {
            AppLog.i(TAG) { "Ignoring \"$action\": the watch has no screen lock" }
            showCommandError(SCREEN_LOCK_NEEDED_MESSAGE)
        }
        return false
    }

    fun toggleWatchBezelFrame() {
        _uiState.update { it.copy(watchBezelFrameEnabled = !it.watchBezelFrameEnabled) }
    }

    fun clearMessages() {
        errorHeldUntilMs = Long.MIN_VALUE
        _uiState.update { it.copy(errorMessage = null, statusBanner = null) }
    }

    fun login(email: String, password: String, region: LucidRegion = _uiState.value.selectedRegion) {
        if (loginJob?.isActive == true || _uiState.value.isRestoringSession || _uiState.value.isAuthenticated) return
        if (email.isBlank() || password.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Enter your Lucid account email and password.")
            }
            return
        }
        loginJob = viewModelScope.launch {
            AppLog.i(TAG) { "Signing in to Lucid Cloud ($region)" }
            _uiState.update {
                it.copy(
                    isLoading = true,
                    selectedRegion = region,
                    errorMessage = null,
                    statusBanner = null
                )
            }
            runCatching {
                repository.login(email.trim(), password, region)
            }.onSuccess { signedInVehicles ->
                val session = repository.getActiveSession()
                val preferredId = resolveSelectedVehicleId(signedInVehicles)
                val rawPreferred = signedInVehicles.firstOrNull { v -> v.vehicleId == preferredId }
                AppLog.i(TAG) { "Signed in" }
                if (autoWakeWindowStartMs != null) restartAutoWakeWindow()
                val preferredVehicle = rawPreferred?.let { settleWake(it) }
                val vehicles = signedInVehicles.replacing(preferredVehicle)
                lastListSuccessAtMs = elapsedRealtimeMs()
                lastFetchSuccessAtMs = lastListSuccessAtMs
                // The password was entered: whoever holds the watch now is the owner, and a
                // screen lock it has now is theirs. One it lacks is noted as before.
                passwordSignInAtMs = lastListSuccessAtMs
                seenWithoutScreenLock = !isDeviceSecure()
                // From here on the canary watches the lock the owner has now. It is set up before
                // the stored mark is cleared, so that an older, broken one cannot set it again.
                if (!seenWithoutScreenLock) lockCanary.armAndCheck()
                repository.setSeenWithoutScreenLock(seenWithoutScreenLock)
                if (seenWithoutScreenLock) lockCanary.disarm()
                _uiState.update {
                    it.copy(
                        isAuthenticated = true,
                        isLoading = false,
                        userEmail = session?.userEmail ?: email.trim(),
                        userDisplayName = listOfNotNull(session?.firstName, session?.lastName)
                            .filter { p -> p.isNotBlank() }
                            .joinToString(" ")
                            .ifBlank { email.trim() },
                        vehicles = vehicles,
                        selectedVehicleId = preferredId,
                        isDemoSession = repository.isDemoSession(),
                        isWakeSettling = wakeSettle.isSettling,
                        hasFreshTelemetry = true,
                        readAtElapsedMs = lastFetchSuccessAtMs,
                        statusBanner = if (vehicles.isEmpty()) {
                            "Signed in, but no vehicles were found on this Lucid account."
                        } else if (preferredVehicle == null) {
                            "Choose a vehicle"
                        } else {
                            "Connected to ${preferredVehicle.nickname}"
                        },
                        errorMessage = null
                    )
                }
                scheduleExpiry()
                if (preferredVehicle != null) {
                    wakeIfAsleep(preferredVehicle)
                }
                if (isPollingPowerStateActive()) {
                    startPollingLoop(pollImmediately = false)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                AppLog.w(TAG) { "Sign-in failed: ${err.javaClass.simpleName}" }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = when {
                            err is LucidApiException && err.grpcStatus == 16 -> "Wrong email or password"
                            else -> userFacingError(err)
                        }
                    )
                }
            }
        }
    }

    fun refreshVehicles() {
        // One list fetch at a time: Lucid allows only a few a minute, and each tap asked again.
        if (vehicleListJob?.isActive == true || rateLimitBackoffJob?.isActive == true) return
        vehicleListJob = viewModelScope.launch {
            val showInteractiveDot = _uiState.value.isInteractive
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isPolling = if (showInteractiveDot) true else it.isPolling,
                    errorMessage = null
                )
            }
            fetchAndApplyVehicleState("refresh", refreshVehicleList = true)
        }
    }

    private var selectorReadAt: Long? = null

    fun openVehicleSelector() {
        AppLog.i(TAG) { "Vehicle selector opened" }
        _uiState.update { it.copy(isSelectingVehicle = true) }
        val now = elapsedRealtimeMs()
        if (rateLimitBackoffJob?.isActive == true || selectorReadAt?.let { now - it in 0L until 12_000L } == true) return
        selectorReadAt = now
        refreshVehicles()
    }

    fun cancelVehicleSelection() {
        _uiState.update { it.copy(isSelectingVehicle = false) }
    }

    private fun leaveVehicle() {
        selectionGeneration++
        // Stop local work. A command already accepted by the cloud cannot be recalled.
        commandJob?.cancel()
        commandJob = null
        lockSecondTryJob?.cancel()
        lockSecondTryJob = null
        invalidateReads()
        wakeJob?.cancel()
        wakeJob = null
        fastPollWindowJob?.cancel()
        clearExpectedChanges()
        discardSeatDraft()
        endSignalCooldown()
        stopFastPollUntil("vehicle changed")
        awaitingPostCommandPoll = false
        autoWakeAttempts = 0
        if (autoWakeWindowStartMs != null) restartAutoWakeWindow()
        wakeFailuresInARow = 0
        wakeHoldReason = null
        errorHeldUntilMs = Long.MIN_VALUE
        reports.reset()
        reportsArrivingSinceMs = null
        reportsProvenSteady = false
        resetWakeSettle()
        _uiState.update {
            it.copy(recentCommands = emptyList(), isWakeSettling = false, isWakingVehicle = false, isCommandPending = false, awaitingVehicleStateLabel = null,
                hasLiveReports = false, isReportOld = false, isCarQuiet = false, hasSteadyReports = false,
                errorMessage = null, statusBanner = null)
        }
    }

    /**
     * Saves [vehicleId] as the vehicle to control. Swapping cars drops any wake-up or command
     * confirmation still pending for the previous car, then wakes the new car if it is asleep.
     */
    fun selectVehicle(vehicleId: String) {
        val vehicle = _uiState.value.vehicles.firstOrNull { it.vehicleId == vehicleId }
        AppLog.i(TAG) { "Vehicle selected" }
        if (vehicle == null) return
        repository.setSelectedVehicleId(vehicleId)
        val switched = vehicleId != _uiState.value.selectedVehicleId
        if (switched) {
            leaveVehicle()
            // A list request still under way has just been made void: polls must not wait for it.
            vehicleListJob?.cancel()
            vehicleListJob = null
            // All that is known about this car comes from the last list of every car, which only
            // sign-in, app start and the selector read: it can be hours old. Old state is not
            // shown as current, and the controls stay frozen until the car's state has been read.
            lastFetchSuccessAtMs = lastListSuccessAtMs
            val listAgeMs = lastListSuccessAtMs?.let { elapsedRealtimeMs() - it }
            if (listAgeMs == null || listAgeMs > TELEMETRY_STALE_AFTER_MS) {
                _uiState.update { it.copy(hasFreshTelemetry = false) }
            }
        }
        val shown = if (switched) settleWake(vehicle) else vehicle
        _uiState.update {
            it.copy(
                vehicles = it.vehicles.replacing(shown),
                isWakeSettling = wakeSettle.isSettling,
                selectedVehicleId = vehicleId, isSelectingVehicle = false, errorMessage = null,
                readAtElapsedMs = lastFetchSuccessAtMs
            )
        }
        scheduleExpiry()
        if (_uiState.value.hasFreshTelemetry) {
            wakeIfAsleep(vehicle)
        }
        // Read the newly chosen car now, not at the next tick.
        if (switched && isPollingPowerStateActive() && _uiState.value.isAuthenticated) {
            startPollingLoop(pollImmediately = rateLimitBackoffJob?.isActive != true)
        }
    }

    /**
     * Returns the active vehicle if commands may be sent to it, or null (and logs why) while the
     * controls are frozen because the car is asleep, its status is unknown, or a previous command
     * has not been confirmed yet.
     */
    private fun isReportOld(vehicle: GravityVehicleSnapshot): Boolean {
        val now = wallClockMs?.invoke() ?: return false
        return vehicle.lastUpdatedMs > 0L && now - vehicle.lastUpdatedMs > REPORT_SILENT_AFTER_MS
    }

    /**
     * Whether [vehicle] has stopped reporting (see [GravityWatchUiState.isCarQuiet]). Either of
     * two signs says that it has not: its newest report is fresh by the watch's clock, or the
     * watch has itself just seen a new one arrive while they keep coming. The second holds
     * whatever the two clocks say: a watch whose clock is off waits a read or two for it and is
     * not locked out. This is asked right after a read, which is when the watch sees a new
     * report: however far apart the reads are, a car that reports is found to have done so. A
     * clock that runs behind makes every report look fresh, which leaves the app as it was
     * before this test.
     */
    private fun isQuiet(vehicle: GravityVehicleSnapshot, liveReports: Boolean): Boolean {
        val now = wallClockMs?.invoke() ?: return false
        if (vehicle.lastUpdatedMs <= 0L || now - vehicle.lastUpdatedMs <= REPORT_QUIET_AFTER_MS) return false
        return !(liveReports && reports.advancedWithin(REPORT_QUIET_AFTER_MS))
    }

    /**
     * Whether a command that is dangerous on a moving car may be sent: unlocking, opening the
     * frunk, the trunk or the charge port, moving the windows, the horn and the lights. Refused,
     * with the reason shown, while the car reports that it is being driven. (A car that has gone
     * silent never gets this far: its controls are held, see [GravityWatchUiState.isCarQuiet].)
     * The app decides this by itself: whether the car would refuse is not known.
     *
     * Locking, closing the frunk and the trunk, climate, seats and charging stay available, for a
     * passenger and because they make the car safer or change nothing outside it.
     */
    private fun maySendWhileDriven(action: String): Boolean {
        val reason = _uiState.value.drivingHazardReason ?: return true
        AppLog.i(TAG) { "Ignoring \"$action\": $reason" }
        showCommandError(reason)
        return false
    }

    private fun controllableVehicle(action: String): GravityVehicleSnapshot? {
        markTelemetryStaleIfOld()
        val state = _uiState.value
        val reason = state.commandLockedReason
        if (reason != null) {
            AppLog.i(TAG) { "Ignoring \"$action\": controls frozen ($reason)" }
            return null
        }
        return state.activeVehicle
    }

    /**
     * Sends a command and keeps the controls frozen until the car's resulting state is known:
     * - [awaitsStateChange]: until polling sees the expected lock/frunk/trunk state (set by the
     *   caller), or [STATE_CONFIRMATION_TIMEOUT_MS] passes.
     * - [refreshAfter]: until a fetch issued after the command completes.
     * The command's optimistic snapshot is discarded; only state reported by Lucid Cloud is shown.
     */
    private fun executeVehicleCommand(
        vehicle: GravityVehicleSnapshot,
        actionLabel: String,
        awaitsStateChange: Boolean = false,
        refreshAfter: Boolean = true,
        secondTry: LockSecondTry? = null,
        block: suspend (GravityVehicleSnapshot) -> Unit
    ) {
        AppLog.i(TAG) { "Command \"$actionLabel\" requested; ${carAtAGlance(vehicle)}" }
        val generation = selectionGeneration
        // Whatever was left to do for the command before this one is over with it.
        lockSecondTry = secondTry
        invalidateReads()
        settlingCommandFailed = false
        commandResult = if (awaitsStateChange) CommandResult.CONFIRMED else CommandResult.ACCEPTED
        errorHeldUntilMs = Long.MIN_VALUE
        _uiState.update {
            it.copy(
                isCommandPending = true,
                awaitingVehicleStateLabel = actionLabel,
                statusBanner = "$actionLabel…",
                errorMessage = null
            )
        }
        if (awaitsStateChange) {
            activateFastPolling()
        }
        // Counted from the tap, on a clock that runs while the watch sleeps.
        val sendBy = elapsedRealtimeMs() + COMMAND_SEND_WINDOW_MS
        commandJob = viewModelScope.launch {
            runCatching {
                withContext(SendDeadline { elapsedRealtimeMs() > sendBy }) { block(vehicle) }
            }.onSuccess {
                if (generation != selectionGeneration) return@launch
                invalidateReads()
                AppLog.i(TAG) { "Command \"$actionLabel\" accepted by Lucid Cloud" }
                secondTry?.sentAtMs = elapsedRealtimeMs()
                awaitingPostCommandPoll = refreshAfter
                _uiState.update {
                    it.copy(
                        isCommandPending = false,
                        statusBanner = if (awaitsStateChange) "Waiting for car…" else "$actionLabel complete",
                        errorMessage = null
                    )
                }
                if (awaitsStateChange) {
                    startConfirmationTimeout(actionLabel)
                }
                if (refreshAfter) {
                    fetchAndApplyVehicleState("post-command fetch")
                    if (generation != selectionGeneration) return@launch
                    awaitingPostCommandPoll = false
                }
                releaseControlsIfSettled()
            }.onFailure { thrown ->
                // What follows goes by the failure itself; only the message names the step.
                val failedStep = (thrown as? CommandStepFailed)?.stepLabel
                val err = (thrown as? CommandStepFailed)?.cause ?: thrown
                if (err is CancellationException) throw err
                if (generation != selectionGeneration) return@launch
                if (err is LucidSessionExpiredException) {
                    handleSessionExpired("command \"$actionLabel\"")
                    return@launch
                }
                AppLog.w(TAG) { "Vehicle command failed: ${err.javaClass.simpleName}" }
                if (awaitsStateChange && err.mayHaveBeenSent()) {
                    // No answer is not a refusal. Calling this "failed" would tell the wearer that
                    // the car stayed locked (or shut) when it may be about to unlock (or open):
                    // keep watching the car, and report what it does.
                    AppLog.w(TAG) { "No answer to the command; watching the car for its effect" }
                    secondTry?.sentAtMs = elapsedRealtimeMs()
                    invalidateReads()
                    awaitingPostCommandPoll = true
                    _uiState.update {
                        it.copy(isCommandPending = false, statusBanner = "Waiting for car…", errorMessage = null)
                    }
                    activateFastPolling()
                    startConfirmationTimeout(actionLabel, UNANSWERED_COMMAND_CONFIRMATION_MS)
                    fetchAndApplyVehicleState("post-command fetch")
                    if (generation != selectionGeneration) return@launch
                    awaitingPostCommandPoll = false
                    releaseControlsIfSettled()
                    return@launch
                }
                if (awaitsStateChange) {
                    clearExpectedChanges()
                }
                // Refused: the wearer is told, and asks again if they still want it.
                if (lockSecondTry === secondTry) lockSecondTry = null
                if (fastPollUntilAction == actionLabel) stopFastPollUntil("command failed")
                if (awaitsStateChange) fastPollWindowJob?.cancel()
                val limited = err.isRateLimit()
                if (limited) startRateLimitBackoff()
                if ((limited || awaitsStateChange) && waitingForPoll && pollingJob?.isActive == true) {
                    startPollingLoop(pollImmediately = false)
                }
                _uiState.update {
                    it.copy(
                        isCommandPending = false,
                        statusBanner = null,
                        // The first request went through: it is the step that is recorded as failed.
                        awaitingVehicleStateLabel = it.awaitingVehicleStateLabel?.let { whole -> failedStep ?: whole }
                    )
                }
                if (!awaitsStateChange && err.mayHaveBeenSent()) {
                    commandResult = CommandResult.UNCONFIRMED
                    showCommandError("$actionLabel not confirmed by car")
                } else {
                    commandResult = CommandResult.FAILED
                    showCommandError("${failedStep ?: actionLabel} failed: ${userFacingError(err)}")
                }
                releaseControlsIfSettled()
            }
        }
    }

    /**
     * Sends the lock or unlock under way a second time when the car evidently never got it.
     * Asked after every read.
     *
     * Lucid Cloud answers "OK" to a command for a car that is not listening, and the car never
     * gets it. An awake Gravity stops reporting for about a minute now and then; the controls
     * are held once that shows ([GravityWatchUiState.isCarQuiet]), but a tap in the first
     * seconds of such a silence cannot be told from any other, and was lost: "not confirmed by
     * car", and the wearer had to notice and tap again.
     *
     * The request names the state that is wanted (locked, unlocked), so sending it twice asks
     * for nothing the first did not. It is sent again, once, when all of this holds:
     * - The first was accepted by Lucid Cloud, or got no answer, at least
     *   [LOCK_SECOND_TRY_AFTER_MS] ago, and the car has not shown its effect. A car that got it
     *   shows it several times sooner.
     * - The car is listening now: it reports an awake state, it is reachable, its reports keep
     *   coming, and this read brought a new one, with the doors in it. (A car that reads as
     *   asleep is sent a wake-up with every command: a second request would bring a second
     *   wake-up, and this sends none.)
     * - Lucid Cloud has not asked for fewer requests just now.
     * - A lock: within [LOCK_SECOND_TRY_WINDOW_MS] of the tap, and no door, frunk or trunk is
     *   open (somebody is at the car, and may have unlocked it since). It only makes the car
     *   safer, and it is what the wearer walked away on, so nobody has to be looking.
     * - An unlock: within [UNLOCK_SECOND_TRY_WINDOW_MS] of the tap, with the watch looked at
     *   ever since (lowered, dimmed or left in between: never), and with everything a tap is
     *   checked for still true: the car is not being driven, its frunk and trunk are known,
     *   the watch's screen lock is trusted.
     *
     * What holds when the request is decided must still hold when it leaves the watch, which
     * can be seconds later on a slow connection: the time limit, and for an unlock the look
     * and the drive check, are asked again at the last point before its bytes go out (see
     * [SendDeadline]).
     *
     * Only locking and unlocking are sent again. The frunk, the trunk, the charge port and the
     * windows move: what a second request does to one that is moving is not known. No wake-up
     * is sent for this, and none sooner.
     */
    private fun sendLockAgainIfLost(vehicle: GravityVehicleSnapshot, liveReports: Boolean) {
        val again = lockSecondTry ?: return
        if (expectedLockState != again.target || again.generation != selectionGeneration) {
            // Confirmed or given up, or another car by now.
            lockSecondTry = null
            return
        }
        val dropped = secondTryDropped(again)
        if (dropped != null) {
            AppLog.i(TAG) { "\"${again.label}\" will not be sent a second time: $dropped" }
            lockSecondTry = null
            return
        }
        val sentAt = again.sentAtMs ?: return // The request itself is still under way.
        val state = _uiState.value
        if (state.isCommandPending || wakeSettle.isSettling) return
        if (!state.isVehicleReachable) {
            again.carWentSilent = true
            return
        }
        if (!vehicle.powerState.isAwake) return
        if (!vehicle.hasBodyReading || !liveReports || !reports.advancedAtLastRead) return
        if (elapsedRealtimeMs() - sentAt < LOCK_SECOND_TRY_AFTER_MS) return
        // Lucid Cloud asked for fewer requests: this one waits like every other.
        if (rateLimitBackoffJob?.isActive == true) return
        if (again.target == LockState.UNLOCKED) {
            if (vehicle.lockState == LockState.UNKNOWN || state.hatchesUnknown) return
            if (state.requireScreenLock && !isScreenLockTrusted()) {
                AppLog.i(TAG) { "\"${again.label}\" will not be sent a second time: the watch's screen lock is not trusted" }
                lockSecondTry = null
                return
            }
        } else if (vehicle.openClosuresText != null) {
            return
        }

        lockSecondTry = null
        AppLog.i(TAG) {
            "Command \"${again.label}\" sent a second time: the car is reporting" +
                (if (again.carWentSilent) " again after a silence" else "") +
                " and shows no effect; ${carAtAGlance(vehicle)}"
        }
        // The first request's wait ends here, or it would be reported as "not confirmed" with
        // this one on its way. The wait for this one starts when it has been answered, like
        // the first one's: see resumeConfirmation.
        confirmations.start(again.label, LOCK_SECOND_TRY_CONFIRMATION_MS)
        activateFastPolling()
        val generation = selectionGeneration
        val sendBy = elapsedRealtimeMs() + COMMAND_SEND_WINDOW_MS
        secondLockRequestUnderWay = true
        secondRequestIsUnlock = again.target == LockState.UNLOCKED
        lockSecondTryJob?.cancel()
        lockSecondTryJob = viewModelScope.launch {
            // Cut short without an answer, it may have left the watch all the same.
            var mayHaveBeenSent = true
            try {
                // Asked again at the last point before the bytes go out, on whichever thread.
                withContext(SendDeadline { elapsedRealtimeMs() > sendBy || secondTryDropped(again) != null }) {
                    repository.setDoorLocks(vehicle, again.target)
                }
                if (generation == selectionGeneration) {
                    AppLog.i(TAG) { "Command \"${again.label}\" accepted by Lucid Cloud the second time" }
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Exception) {
                if (generation != selectionGeneration) return@launch
                if (err is LucidSessionExpiredException) {
                    handleSessionExpired("command \"${again.label}\"")
                    return@launch
                }
                AppLog.w(TAG) { "Second request of the command failed: ${err.javaClass.simpleName}" }
                if (err.isRateLimit()) startRateLimitBackoff()
                mayHaveBeenSent = err.mayHaveBeenSent()
            } finally {
                secondLockRequestUnderWay = false
                if (generation == selectionGeneration && _uiState.value.isAuthenticated) {
                    if (hasPendingExpectedChanges()) {
                        // Refused, or never sent: there is nothing to wait for. The car is read
                        // once more and the wearer is told, as at the end of any wait.
                        if (!mayHaveBeenSent) confirmations.start(again.label, 0L)
                        resumeConfirmation()
                    }
                    // The car may have shown the wanted state while this was in flight.
                    releaseControlsIfSettled()
                }
            }
        }
    }

    /**
     * Why the lock or unlock under way is not sent a second time any more; null while it may be.
     * Asked from the thread that sends the request as well: it reads the screen's state and a
     * clock, and changes nothing.
     */
    private fun secondTryDropped(again: LockSecondTry): String? {
        val state = _uiState.value
        return when {
            elapsedRealtimeMs() - again.tappedAtMs > again.windowMs ->
                "the tap is more than ${again.windowMs / 1000}s old"
            again.target != LockState.UNLOCKED -> null
            !state.isInteractive || state.promptEpoch != again.lookedAtEpoch ->
                "the watch was not looked at all the while"
            state.drivingHazardReason != null -> state.drivingHazardReason
            else -> null
        }
    }

    /**
     * The time to confirm [actionLabel] is up, and it is a lock that may still be sent a second
     * time: the car went silent, and has not come back yet. Its silences last about a minute,
     * so the wait is extended once: by as much again, or by what is left of the time in which
     * it may be sent, whichever is less. True when it was. Not on a dimmed watch, which reads
     * too seldom to see that the car is back; and never for an unlock, whose time is up by
     * then.
     */
    private fun extendWaitForSecondTry(actionLabel: String): Boolean {
        val again = lockSecondTry ?: return false
        if (again.label != actionLabel || expectedLockState != again.target || again.sentAtMs == null) return false
        // Only for a car the watch has seen go silent: one that kept reporting was sent the
        // second request long ago, and one that shows nothing either way gets the usual wait.
        if (!again.carWentSilent || again.waitExtended || secondTryDropped(again) != null) return false
        if (!_uiState.value.isInteractive) return false
        again.waitExtended = true
        val left = again.windowMs - (elapsedRealtimeMs() - again.tappedAtMs)
        val more = left.coerceIn(1_000L, STATE_CONFIRMATION_TIMEOUT_MS)
        AppLog.i(TAG) {
            "\"$actionLabel\" not confirmed, and the car has not been listening: waiting " +
                "${more / 1000}s more to send it a second time"
        }
        startConfirmationTimeout(actionLabel, more)
        return true
    }

    /**
     * Gives up waiting for the car to confirm [actionLabel] after [STATE_CONFIRMATION_TIMEOUT_MS] of
     * polling time. Time while the app is not polling (screen off, app stopped) does not count:
     * watches dim after 7-15 s, and the car usually confirms in the meantime; the poll made when the
     * app returns then shows it, instead of a false "not confirmed".
     */
    private fun startConfirmationTimeout(actionLabel: String, timeoutMs: Long = STATE_CONFIRMATION_TIMEOUT_MS) {
        confirmations.start(actionLabel, timeoutMs)
        resumeConfirmation()
    }

    private fun resumeConfirmation() {
        if (!isPollingPowerStateActive()) return
        // The wait for a second request starts when that request has been answered.
        if (secondLockRequestUnderWay) return
        confirmations.resume { actionLabel ->
            if (!hasPendingExpectedChanges()) return@resume
            deadlineReadJob?.cancel()
            deadlineReadJob = viewModelScope.launch {
                // The time is up, but the last poll can be a whole idle interval old (ten seconds
                // on the saver profile), or not made yet when the app has just come back. Ask the
                // car once more before saying it did nothing.
                fetchAndApplyVehicleState("confirmation deadline read")
                if (!hasPendingExpectedChanges()) return@launch
                // That read sent the lock or unlock once more: it has a wait of its own now.
                if (confirmations.isWaiting) return@launch
                if (extendWaitForSecondTry(actionLabel)) return@launch
                // Warnings are written in release builds too: they do not name the command, which
                // can carry a value (a temperature, a charge limit).
                AppLog.w(TAG) { "Command not confirmed by car in time" }
                AppLog.i(TAG) {
                    "not confirmed: \"$actionLabel\"; " +
                        (_uiState.value.activeVehicle?.let { carAtAGlance(it) } ?: "no car")
                }
                // Of two requests the car may show one: then only the other is unconfirmed, and
                // that is the one the message and the recent commands list name.
                val unconfirmedPart = expectedCondition?.unconfirmedPart?.let { part ->
                    _uiState.value.activeVehicle?.let(part)
                }
                expectedLockState = null
                expectedFrunkOpen = null
                expectedRearTrunkOpen = null
                expectedCondition = null
                lockSecondTry = null
                if (fastPollUntilAction == actionLabel) stopFastPollUntil("not confirmed")
                commandResult = CommandResult.UNCONFIRMED
                if (unconfirmedPart != null) {
                    _uiState.update { it.copy(awaitingVehicleStateLabel = it.awaitingVehicleStateLabel?.let { unconfirmedPart }) }
                }
                showCommandError("${unconfirmedPart ?: actionLabel} not confirmed by car")
                releaseControlsIfSettled()
            }
        }
    }

    /** Manually requests a wake-up, even while the watch is in ambient mode. */
    /**
     * A wake-up the wearer asks for: by a tap on the status line, which is offered for a car
     * that reads as asleep or silent (see [GravityWatchUiState.canWakeManually]), or on the
     * Details page ([fromDetails]).
     *
     * The Details page asks nothing of the car's last report, and needs no read that got
     * through: it is the way to wake a car whose report is wrong about it (a car that went
     * quiet a few seconds ago still reads as awake, and so does one seen from a watch whose
     * clock runs behind), or whose state cannot be read at all just now. It keeps to the pace
     * of wake-ups like every other one. What became of it is listed under "Recent" there.
     */
    fun wakeVehicle(fromDetails: Boolean = false) {
        val current = _uiState.value.activeVehicle ?: return
        if (isWakeHeld()) {
            AppLog.i(TAG) { "Ignoring wake request: wake already in progress" }
            // The last wake-up failed or was refused and the next one has to wait: say so. A tap
            // that changes nothing on the screen is taken for a tap that missed, and repeated.
            wakeHoldReason?.let { showCommandError(it, feedback = false, failsCommand = false) }
            return
        }
        // The user asked: this attempt does not count, and automatic retries may follow it again.
        autoWakeAttempts = 0
        restartAutoWakeWindow()
        requestWake(current, record = fromDetails)
        activateFastPolling()
    }

    /**
     * Unlocks a locked car, locks any other (also one whose lock state is unknown). Prefer
     * [setLock] where the wanted state is known.
     */
    fun toggleLock() {
        val current = _uiState.value.activeVehicle ?: return
        setLock(if (current.lockState == LockState.LOCKED) LockState.UNLOCKED else LockState.LOCKED)
    }

    /**
     * Locks or unlocks the doors. The caller names the state it wants, so a confirmation the user
     * answered for "Unlock" can never turn into "Lock" because the car's state changed meanwhile;
     * nothing is sent when the car already reports [target]. A car whose lock state is unknown can
     * be locked (that only makes it safer, and is confirmed once it reports LOCKED), never unlocked.
     */
    fun setLock(target: LockState) {
        if (target != LockState.LOCKED && target != LockState.UNLOCKED) return
        val label = if (target == LockState.LOCKED) "Locking doors" else "Unlocking doors"
        val current = controllableVehicle(label) ?: return
        if (current.lockState == LockState.UNKNOWN && target != LockState.LOCKED) {
            AppLog.i(TAG) { "Ignoring \"$label\": the car reports no lock state" }
            return
        }
        if (current.lockState == target) {
            AppLog.i(TAG) { "Ignoring \"$label\": doors already ${target.displayName}" }
            return
        }
        if (target == LockState.UNLOCKED && !maySendWhileDriven(label)) return
        if (target == LockState.UNLOCKED && !mayOpenCar("unlock doors")) return
        expectedLockState = target
        val secondTry = LockSecondTry(target, label, selectionGeneration, _uiState.value.promptEpoch, elapsedRealtimeMs())
        executeVehicleCommand(current, label, awaitsStateChange = true, secondTry = secondTry) { vehicle ->
            repository.setDoorLocks(vehicle, target)
        }
    }

    fun toggleFrunk() {
        val current = _uiState.value.activeVehicle ?: return
        setFrunkOpen(!current.frunkState.isOpen)
    }

    /** Opens or closes the frunk; nothing is sent when it is already that way. See [setLock]. */
    fun setFrunkOpen(open: Boolean) {
        val label = if (open) "Opening Frunk" else "Closing Frunk"
        val current = controllableVehicle(label) ?: return
        if (current.frunkState == DoorState.UNKNOWN) {
            AppLog.i(TAG) { "Ignoring \"$label\": the car reports no frunk state" }
            return
        }
        if (current.frunkState.confirms(open)) {
            AppLog.i(TAG) { "Ignoring \"$label\": frunk already ${current.frunkState.displayName}" }
            return
        }
        if (open && !maySendWhileDriven(label)) return
        if (open && !mayOpenCar("open frunk")) return
        val nextState = if (open) DoorState.OPEN else DoorState.CLOSED
        expectedFrunkOpen = open
        executeVehicleCommand(current, label, awaitsStateChange = true) { vehicle ->
            repository.setFrunkState(vehicle, nextState)
        }
    }

    fun toggleRearTrunk() {
        val current = _uiState.value.activeVehicle ?: return
        setRearTrunkOpen(!current.rearTrunkState.isOpen)
    }

    /** Opens or closes the rear trunk; nothing is sent when it is already that way. See [setLock]. */
    fun setRearTrunkOpen(open: Boolean) {
        val label = if (open) "Opening Rear Trunk" else "Closing Rear Trunk"
        val current = controllableVehicle(label) ?: return
        if (current.rearTrunkState == DoorState.UNKNOWN) {
            AppLog.i(TAG) { "Ignoring \"$label\": the car reports no trunk state" }
            return
        }
        if (current.rearTrunkState.confirms(open)) {
            AppLog.i(TAG) { "Ignoring \"$label\": trunk already ${current.rearTrunkState.displayName}" }
            return
        }
        if (open && !maySendWhileDriven(label)) return
        if (open && !mayOpenCar("open trunk")) return
        val nextState = if (open) DoorState.OPEN else DoorState.CLOSED
        expectedRearTrunkOpen = open
        executeVehicleCommand(current, label, awaitsStateChange = true) { vehicle ->
            repository.setRearTrunkState(vehicle, nextState)
        }
    }

    /**
     * Sends a command whose effect the car must confirm: controls stay frozen until a poll shows
     * [isMet], or [STATE_CONFIRMATION_TIMEOUT_MS] of polling passes.
     */
    private fun executeConfirmedCommand(
        vehicle: GravityVehicleSnapshot,
        actionLabel: String,
        expectation: String,
        isMet: (GravityVehicleSnapshot) -> Boolean,
        unconfirmedPart: ((GravityVehicleSnapshot) -> String?)? = null,
        block: suspend (GravityVehicleSnapshot) -> Unit
    ) {
        expectedCondition = ExpectedCondition(expectation, isMet, unconfirmedPart)
        executeVehicleCommand(vehicle, actionLabel, awaitsStateChange = true, block = block)
    }

    fun toggleChargePort() {
        val current = _uiState.value.activeVehicle ?: return
        setChargePortOpen(!current.chargePortState.isOpen)
    }

    /** Opens or closes the charge port door; nothing is sent when it is already that way. */
    fun setChargePortOpen(open: Boolean) {
        val label = if (open) "Opening Charge Port" else "Closing Charge Port"
        val current = controllableVehicle(label) ?: return
        if (!current.hasPoweredChargePortDoor) {
            // The Gravity's port door is manual: the car would never confirm a command.
            AppLog.i(TAG) { "Ignoring \"$label\": ${current.model.displayName} has no powered port door" }
            return
        }
        if (current.chargeState.isCablePluggedIn) {
            // The car won't move the port door with a cable connected.
            AppLog.i(TAG) { "Ignoring \"$label\": charge cable connected" }
            return
        }
        // With no reading the port would be taken for closed, and "open" sent to it.
        if (current.chargePortState == DoorState.UNKNOWN) return
        if (current.chargePortState.confirms(open)) {
            AppLog.i(TAG) { "Ignoring \"$label\": port already ${current.chargePortState.displayName}" }
            return
        }
        if (open && !maySendWhileDriven(label)) return
        if (open && !mayOpenCar("open charge port")) return
        val nextState = if (open) DoorState.OPEN else DoorState.CLOSED
        executeConfirmedCommand(
            current,
            actionLabel = label,
            expectation = "charge port ${nextState.displayName}",
            isMet = { it.hasBodyReading && it.chargePortState.confirms(open) }
        ) { vehicle ->
            repository.setChargePortState(vehicle, nextState)
        }
    }

    /** Turns cabin climate on at the car's current target temperature, or off. */
    /** Climate on when it is off, off when it is on; for a caller that shows no state. */
    fun toggleClimatePrecondition() {
        val current = _uiState.value.activeVehicle ?: return
        setClimate(!current.hvacPower.isActive)
    }

    /**
     * Turns cabin climate on or off. The caller names what it wants, taken from what was on screen
     * at the tap: a report that arrives a moment earlier can then not turn "on" into "off".
     */
    fun setClimate(on: Boolean) {
        val action = if (on) "start climate" else "stop climate"
        val current = controllableVehicle(action) ?: return
        if (current.hvacPower.isActive == on) {
            AppLog.i(TAG) { "Ignoring \"$action\": climate is already ${if (on) "on" else "off"}" }
            return
        }
        if (on && !current.hasCabinTarget) return
        // Not on a car that is being driven: its windows may fog. The driver has the car's controls.
        if (!on && !maySendWhileDriven(action)) return
        executeConfirmedCommand(
            current,
            actionLabel = if (on) "Starting Climate" else "Stopping Climate",
            expectation = "climate ${if (on) "on" else "off"}",
            // "Off" is a report that says off, not one that says nothing.
            isMet = { if (on) it.hvacPower.isActive else it.hvacPower.isKnownOff }
        ) { vehicle ->
            repository.setCabinTemperature(
                vehicle = vehicle,
                temperatureCelsius = if (on) vehicle.targetTempCelsius else null
            )
        }
    }

    /**
     * Sets the cabin target temperature. Lucid's SetCabinTemperature always carries a power mode,
     * so this also turns cabin climate on, as preconditioning.
     */
    fun setCabinTargetTemperature(celsius: Double) {
        if (!celsius.isFinite()) return
        val current = controllableVehicle("set cabin temperature") ?: return
        if (current.hvacPower == HvacPower.KEEP_TEMP) {
            // Keep Climate holds the cabin for whoever is in the car. The only mode this command
            // can carry is preconditioning, which ends by itself: do not swap one for the other.
            AppLog.i(TAG) { "Ignoring \"set cabin temperature\": Keep Climate is on" }
            showCommandError(KEEP_CLIMATE_ON_MESSAGE)
            return
        }
        val target = celsius.coerceIn(MIN_CABIN_TEMP_C, MAX_CABIN_TEMP_C)
        executeConfirmedCommand(
            current,
            actionLabel = if (current.hvacPower.isActive) "Setting Cabin Temp" else "Starting Climate",
            expectation = "climate on at ${String.format(Locale.US, "%.1f", target)}°C",
            // The car may round the setpoint (e.g. to 0.5 °C), so accept anything close.
            isMet = { it.hasCabinTarget && it.hvacPower.isActive && abs(it.targetTempCelsius - target) < 0.5 }
        ) { vehicle ->
            repository.setCabinTemperature(vehicle, target)
        }
    }

    /**
     * Vents all windows, or closes them all ([vent] false). Only from a known state and only when
     * there is something to do: a window is never moved on a guess.
     */
    fun setAllWindows(vent: Boolean) {
        val action = if (vent) "crack windows" else "close windows"
        val current = controllableVehicle(action) ?: return
        when (current.windowState) {
            WindowState.OPEN, WindowState.PARTIAL -> if (vent) {
                AppLog.i(TAG) { "Ignoring \"$action\": windows are already open" }
                return
            }
            WindowState.CLOSED -> if (!vent) {
                AppLog.i(TAG) { "Ignoring \"$action\": windows are already closed" }
                return
            }
            else -> {
                AppLog.i(TAG) { "Ignoring \"$action\": window state is not known" }
                return
            }
        }
        // Both ways: a window going up meets an arm on the sill as surely as one going down.
        if (!maySendWhileDriven(action)) return
        if (vent && !mayOpenCar("crack windows")) return
        executeConfirmedCommand(
            current,
            actionLabel = if (vent) "Cracking Windows" else "Closing Windows",
            expectation = "windows ${if (vent) "open" else "closed"}",
            isMet = { it.windowState == (if (vent) WindowState.OPEN else WindowState.CLOSED) }
        ) { vehicle ->
            repository.setAllWindows(vehicle, vent)
        }
    }

    /** Max AC on when it is off, off when it is on; for a caller that shows no state. */
    fun toggleMaxAc() {
        val current = _uiState.value.activeVehicle ?: return
        setMaxAc(!current.maxAcEnabled)
    }

    /**
     * Max AC on, or off. Turning it off leaves climate as it is, as the Lucid app does: the watch
     * cannot know who is in the car by then, so it never switches climate off by itself.
     */
    fun setMaxAc(on: Boolean) {
        val action = if (on) "max AC on" else "max AC off"
        val current = controllableVehicle(action) ?: return
        if (current.maxAcEnabled == on) {
            AppLog.i(TAG) { "Ignoring \"$action\": already so" }
            return
        }
        executeConfirmedCommand(
            current,
            actionLabel = if (on) "Enabling Max AC" else "Disabling Max AC",
            expectation = action,
            isMet = { it.maxAcEnabled == on }
        ) { vehicle ->
            repository.setMaxAc(vehicle, on)
        }
    }

    /** Max Defrost on when it is off, off when it is on; for a caller that shows no state. */
    fun toggleDefrost() {
        val current = _uiState.value.activeVehicle ?: return
        setDefrost(!current.defrostState.isEnabled)
    }

    /** Max Defrost on, or off; like [setMaxAc], turning it off leaves climate as it is. */
    fun setDefrost(on: Boolean) {
        val action = if (on) "defrost on" else "defrost off"
        val current = controllableVehicle(action) ?: return
        if (current.defrostState.isEnabled == on) {
            AppLog.i(TAG) { "Ignoring \"$action\": already so" }
            return
        }
        // The windscreen of a car that is being driven is not cleared less from a wrist.
        if (!on && !maySendWhileDriven(action)) return
        val target = if (on) DefrostState.ON else DefrostState.OFF
        executeConfirmedCommand(
            current,
            actionLabel = if (on) "Enabling Max Defrost" else "Disabling Defrost",
            expectation = if (on) DefrostState.ON.displayName else "defrost off",
            isMet = { it.defrostState == target }
        ) { vehicle ->
            repository.setDefrost(vehicle, target)
        }
    }

    /**
     * A tap on a seat in the seat diagram: steps its [kind] level Off -> High -> Med -> Low -> Off.
     * Nothing is sent until taps stop for [SEAT_TAP_SETTLE_MS], so several seats and levels can be
     * set with one command.
     */
    fun tapSeat(seat: ClimateSeat, kind: SeatClimateKind) {
        val vehicle = seatDiagramVehicle("tap ${seat.label.lowercase()} seat") ?: return
        val draft = _uiState.value.seatDraft ?: vehicle.seatClimate.also { seatDraftBase = it }
        val next = draft.level(seat, kind).nextTap()
        _uiState.update { it.copy(seatDraft = draft.with(seat, kind, next)) }
        scheduleSeatDraftSend()
    }

    /**
     * A tap on the steering wheel in the seat diagram: on/off on cars that report no level (the
     * Air, where "on" is sent as LEVEL_2: Lucid Cloud rejects LEVEL_1 and LEVEL_3 for an Air, and
     * LEVEL_2 is what the BearTalk Lucid client sends), otherwise L3 -> L2 -> L1 -> Off.
     */
    fun tapSteeringWheel() {
        val vehicle = seatDiagramVehicle("tap steering wheel") ?: return
        val current = _uiState.value.steeringDraft ?: vehicle.steeringHeaterSetting
        val next = if (vehicle.hasOnOffSteeringHeater) {
            if (current.bars > 0) SteeringWheelHeaterLevel.OFF else SteeringWheelHeaterLevel.LEVEL_2
        } else {
            current.nextTap()
        }
        _uiState.update { it.copy(steeringDraft = next) }
        scheduleSeatDraftSend()
    }

    private fun seatDiagramVehicle(action: String): GravityVehicleSnapshot? {
        if (seatDraftSent) {
            AppLog.i(TAG) { "Ignoring \"$action\": seat changes already sent" }
            return null
        }
        return controllableVehicle(action)
    }

    private fun scheduleSeatDraftSend() {
        seatSendJob?.cancel()
        seatSendJob = viewModelScope.launch {
            delay(SEAT_TAP_SETTLE_MS)
            seatSendJob = null
            sendSeatDraft()
        }
    }

    private fun discardSeatDraft() {
        seatSendJob?.cancel()
        seatSendJob = null
        seatDraftSent = false
        seatDraftBase = null
        _uiState.update { it.copy(seatDraft = null, steeringDraft = null) }
    }

    /** Sends whatever the seat diagram taps changed, as one confirmed command. */
    private fun sendSeatDraft() {
        val state = _uiState.value
        val vehicle = controllableVehicle("send seat changes")
        if (vehicle == null) {
            // The controls froze between the last tap and now (a read failed, another command
            // is under way). The taps are given up, and the wearer is told: the diagram goes
            // back to the car's levels, which looked like a "seat heat off" that had gone
            // through.
            val seatsTapped = state.seatDraft?.let { draft ->
                val base = seatDraftBase
                base != null && SEAT_LEVELS.any { (seat, kind) -> draft.level(seat, kind).bars != base.level(seat, kind).bars }
            } == true
            val wheelTapped = state.steeringDraft?.let { wheel ->
                state.activeVehicle?.let { car -> wheel.bars != car.steeringHeaterSetting.bars } ?: true
            } == true
            discardSeatDraft()
            if (seatsTapped || wheelTapped) {
                val label = when {
                    seatsTapped && wheelTapped -> "Setting Seats & Wheel"
                    seatsTapped -> "Setting Seats"
                    else -> if ((state.steeringDraft?.bars ?: 0) > 0) "Steering Heat On" else "Steering Heat Off"
                }
                AppLog.w(TAG) { "\"$label\" not sent: controls frozen" }
                showCommandError("$label failed: $NOT_SENT_IN_TIME_MESSAGE", failsCommand = false)
            }
            return
        }
        // Only the levels the wearer changed are sent. The draft holds all of them, as the car
        // had them at the first tap: a level it still has from then (seatDraftBase) may have been
        // changed in the car since, and sending it again would undo that (the driver's seat heat
        // back on, a second after the driver turned it off, because the passenger's was tapped).
        // A level the car already reports is not sent either, nor one this car does not have.
        val draft = state.seatDraft
        val base = seatDraftBase
        val car = vehicle.seatClimate
        val tapped = if (draft == null) emptyList() else SEAT_LEVELS.filter { (seat, kind) ->
            val wanted = draft.level(seat, kind).bars
            wanted != car.level(seat, kind).bars &&
                (base == null || wanted != base.level(seat, kind).bars) &&
                (seat != ClimateSeat.REAR || vehicle.showsRearSeatHeat) &&
                (seat != ClimateSeat.PASSENGER || kind != SeatClimateKind.COOL || vehicle.showsSeatCooling)
        }
        // A seat runs heat or cooling, not both: one that is turned on takes the other off with
        // it, also when the other came on in the car after the taps began.
        val changed = if (draft == null) tapped else tapped + SEAT_LEVELS.filter { (seat, kind) ->
            (seat to kind) !in tapped && !draft.level(seat, kind).isOn && car.level(seat, kind).isOn &&
                tapped.any { (other, otherKind) -> other == seat && otherKind != kind && draft.level(other, otherKind).isOn }
        }
        val seats = draft?.takeIf { changed.isNotEmpty() }
        /** The draft's level for a seat that is sent; null leaves that seat out of the request. */
        fun sent(seat: ClimateSeat, kind: SeatClimateKind): SeatClimateMode? =
            seats?.level(seat, kind)?.takeIf { (seat to kind) in changed }
        val wheel = state.steeringDraft?.takeUnless { it.bars == vehicle.steeringHeaterSetting.bars }
        if (seats == null && wheel == null) {
            discardSeatDraft()
            return
        }
        seatDraftSent = true
        val label = when {
            seats != null && wheel != null -> "Setting Seats & Wheel"
            seats != null -> "Setting Seats"
            wheel!!.bars > 0 -> "Steering Heat On"
            else -> "Steering Heat Off"
        }
        // The steering wheel request by its own name, for when it fails after the seats were set.
        val wheelStep = if ((wheel?.bars ?: 0) > 0) "Steering Heat On" else "Steering Heat Off"
        // Only what was sent is waited for: a seat somebody sets in the car meanwhile is not
        // this command's, and must not turn its result into "not confirmed".
        fun seatsShown(polled: GravityVehicleSnapshot): Boolean = seats == null || changed.all { (seat, kind) ->
            polled.seatClimate.level(seat, kind).bars == seats.level(seat, kind).bars
        }
        fun wheelShown(polled: GravityVehicleSnapshot): Boolean =
            wheel == null || polled.steeringHeaterSetting.bars == wheel.bars
        executeConfirmedCommand(
            vehicle,
            actionLabel = label,
            expectation = listOfNotNull(
                seats?.let {
                    changed.joinToString(", ") { (seat, kind) ->
                        "${seat.label.lowercase()} ${kind.label.lowercase()} ${it.level(seat, kind).displayName}"
                    }
                },
                wheel?.let { "steering heat ${it.displayName}" }
            ).joinToString("; "),
            isMet = { polled -> seatsShown(polled) && wheelShown(polled) },
            // With both sent and only one shown by the car, the other is what was not confirmed:
            // "Setting Seats & Wheel not confirmed" would be wrong by half.
            unconfirmedPart = { polled ->
                when {
                    seats == null || wheel == null -> null
                    seatsShown(polled) && !wheelShown(polled) -> wheelStep
                    wheelShown(polled) && !seatsShown(polled) -> "Setting Seats"
                    else -> null
                }
            }
        ) { target ->
            if (seats != null) {
                repository.setSeatClimate(
                    vehicle = target,
                    driverHeat = sent(ClimateSeat.DRIVER, SeatClimateKind.HEAT),
                    driverVent = sent(ClimateSeat.DRIVER, SeatClimateKind.COOL),
                    passengerHeat = sent(ClimateSeat.PASSENGER, SeatClimateKind.HEAT),
                    rearHeat = sent(ClimateSeat.REAR, SeatClimateKind.HEAT),
                    passengerVent = sent(ClimateSeat.PASSENGER, SeatClimateKind.COOL)
                )
            }
            if (wheel != null) {
                try {
                    repository.setSteeringWheelHeater(target, wheel)
                } catch (err: CancellationException) {
                    throw err
                } catch (err: Throwable) {
                    // With the seats set, "Setting Seats & Wheel failed" would be wrong by half.
                    throw if (seats != null) CommandStepFailed(wheelStep, err) else err
                }
            }
        }
    }

    /** Battery preconditioning on when it is off, off when it is on. */
    fun toggleBatteryPreconditioning() {
        val current = _uiState.value.activeVehicle ?: return
        setBatteryPreconditioning(!current.batteryPreconStatus.isEnabled)
    }

    /** Battery preconditioning on, or off, as the caller saw it on screen. */
    fun setBatteryPreconditioning(on: Boolean) {
        val action = if (on) "start battery precon" else "stop battery precon"
        val current = controllableVehicle(action) ?: return
        if (current.batteryPreconStatus.isEnabled == on) {
            AppLog.i(TAG) { "Ignoring \"$action\": already so" }
            return
        }
        val label = if (on) "Starting Battery Precon" else "Stopping Battery Precon"
        // Confirmed by the car, like the other commands that change it. "Accepted" only says
        // that Lucid Cloud took the request: a car that never starts warming its battery, or
        // goes on warming it after "stop", was reported as done, with nothing said later.
        executeConfirmedCommand(
            current,
            actionLabel = label,
            expectation = if (on) "battery preconditioning on" else "battery preconditioning off",
            isMet = { it.batteryPreconStatus.isEnabled == on }
        ) { vehicle ->
            repository.setBatteryPreconditioning(vehicle, if (on) BatteryPreconStatus.ON else BatteryPreconStatus.OFF)
        }
    }

    fun setChargeLimit(limitPercent: Int) {
        val current = controllableVehicle("set charge limit") ?: return
        val clamped = limitPercent.coerceIn(MIN_CHARGE_LIMIT_PERCENT, MAX_CHARGE_LIMIT_PERCENT)
        executeConfirmedCommand(
            current,
            actionLabel = "Charge Limit $clamped%",
            expectation = "charge limit $clamped%",
            isMet = { it.hasChargeLimit && it.chargeLimitPercent == clamped }
        ) { vehicle ->
            repository.setChargeLimit(vehicle, clamped)
        }
    }

    /** Sets the AC charging current limit (charge rate). */
    fun setChargeCurrentLimit(amps: Int) {
        val current = controllableVehicle("set charge rate") ?: return
        if (!canSetChargeRate(current)) {
            // With no cable in and no rate reported there is no session to set a rate for, and
            // the car could never confirm one: the controls would freeze until the timeout.
            AppLog.i(TAG) { "Ignoring \"set charge rate\": no charging session" }
            return
        }
        val clamped = amps.coerceIn(MIN_CHARGE_CURRENT_AMPS, maxChargeCurrentAmps(current))
        executeConfirmedCommand(
            current,
            actionLabel = "Charge Rate $clamped A",
            expectation = "charge rate $clamped A",
            isMet = { it.sessionAcCurrentLimitAmps == clamped }
        ) { vehicle ->
            repository.setAcCurrentLimit(vehicle, clamped)
        }
    }

    /** Starts charging when a cable is connected and the car is not charging; otherwise stops it. */
    fun toggleCharging() {
        val current = _uiState.value.activeVehicle ?: return
        setCharging(!current.chargeState.isActivelyCharging)
    }

    /**
     * Starts or stops charging. The caller names what it wants, so answering "Stop Charging?" can
     * never start a charge that ended while the question was on screen.
     */
    fun setCharging(start: Boolean) {
        if (!start) {
            stopCharging()
            return
        }
        val current = controllableVehicle("start charging") ?: return
        if (current.chargeState.isActivelyCharging) {
            AppLog.i(TAG) { "Ignoring \"start charging\": already charging" }
            return
        }
        if (!current.chargeState.isCablePluggedIn) {
            AppLog.i(TAG) { "Ignoring \"start charging\": no charge cable connected" }
            return
        }
        // The car has taken the command once it reports a starting stage (Connecting ... Preparing),
        // which can last a while before Charging: release the controls then, but keep polling fast
        // until it is actually charging.
        // Register before dispatch because Main.immediate can report failure inline.
        pollFastUntil(CHARGE_START_FAST_POLL_MAX_MS, forAction = START_CHARGE_LABEL) {
            it.chargeState.isActivelyCharging || !it.chargeState.isCablePluggedIn || it.chargeState.isFault
        }
        executeConfirmedCommand(
            current,
            actionLabel = START_CHARGE_LABEL,
            expectation = "charging starting",
            isMet = { it.chargeState.isActivelyCharging || it.chargeState.isStartingCharge }
        ) { vehicle ->
            repository.setChargingActive(vehicle, true)
        }
    }

    fun stopCharging() {
        val current = controllableVehicle("stop charging") ?: return
        if (!current.chargeState.isActivelyCharging) {
            AppLog.i(TAG) { "Ignoring \"stop charging\": not charging" }
            return
        }
        executeConfirmedCommand(
            current,
            actionLabel = "Stopping Charge",
            expectation = "charging stopped",
            // A report that names no charge state has not said the charge stopped.
            isMet = { !it.chargeState.isActivelyCharging && it.chargeState != ChargeState.UNKNOWN }
        ) { vehicle ->
            repository.setChargingActive(vehicle, false)
        }
    }

    fun flashLights() {
        val current = controllableVehicle("flash lights") ?: return
        if (isSignalHeldBack("flash lights")) return
        if (!maySendWhileDriven("flash lights")) return
        executeVehicleCommand(current, FLASH_LABEL, refreshAfter = false) { vehicle ->
            repository.flashLights(vehicle)
        }
        startSignalCooldown(FLASH_LABEL)
    }

    fun honkHorn() {
        val current = controllableVehicle("honk horn") ?: return
        if (isSignalHeldBack("honk horn")) return
        if (!maySendWhileDriven("honk horn")) return
        executeVehicleCommand(current, HONK_LABEL, refreshAfter = false) { vehicle ->
            repository.honkHorn(vehicle)
        }
        startSignalCooldown(HONK_LABEL)
    }

    /** True (and logged) while a honk or a flash was sent less than [SIGNAL_COOLDOWN_MS] ago. */
    private fun isSignalHeldBack(action: String): Boolean {
        if (!_uiState.value.isSignalCoolingDown) return false
        AppLog.i(TAG) { "Ignoring \"$action\": horn or lights were sent a moment ago" }
        return true
    }

    /**
     * Holds the horn and the lights back from now until [SIGNAL_COOLDOWN_MS] after the command
     * just started has been answered, whatever the answer: a request that failed may have reached
     * the car all the same.
     */
    private fun startSignalCooldown(actionLabel: String) {
        val sending = commandJob
        signalCooldownJob?.cancel()
        _uiState.update { it.copy(isSignalCoolingDown = true, signalCooldownLabel = "$actionLabel…") }
        signalCooldownJob = viewModelScope.launch {
            sending?.join()
            delay(SIGNAL_COOLDOWN_MS)
            _uiState.update { it.copy(isSignalCoolingDown = false, signalCooldownLabel = null) }
        }
    }

    private fun endSignalCooldown() {
        signalCooldownJob?.cancel()
        signalCooldownJob = null
        _uiState.update { it.copy(isSignalCoolingDown = false, signalCooldownLabel = null) }
    }

    /**
     * Signs out: forgets the session on the watch right away, then tells Lucid Cloud to end it
     * (best effort) so its tokens stop working.
     */
    fun logout() {
        AppLog.i(TAG) { "Signing out" }
        val session = repository.getActiveSession()
        clearSignedInState()
        // The wearer's own sign-out takes the log with it (a watch that is handed on). A sign-in
        // that expired by itself does not: what led up to it is what the log is for.
        repository.eraseDiagnosticLog()
        _uiState.update { it.copy(diagnosticLog = false) }
        if (session != null) {
            viewModelScope.launch {
                try {
                    repository.revokeSession(session)
                } catch (err: CancellationException) {
                    throw err
                } catch (err: Throwable) {
                    AppLog.w(TAG) { "Remote sign-out failed: ${err.javaClass.simpleName}" }
                }
            }
        }
    }

    /**
     * The session was rejected and could not be refreshed: back to the sign-in screen, saying why,
     * instead of polling forever with a session that no longer works.
     */
    private fun handleSessionExpired(source: String) {
        if (!_uiState.value.isAuthenticated) return
        AppLog.w(TAG) { "Sign-in expired; returning to sign-in" }
        AppLog.i(TAG) { "sign-in expired during $source" }
        clearSignedInState()
        _uiState.update { it.copy(errorMessage = SESSION_EXPIRED_MESSAGE) }
    }

    /** Stops everything tied to the signed-in account and shows the sign-in screen. */
    private fun clearSignedInState() {
        loginJob?.cancel()
        loginJob = null
        commandJob?.cancel()
        commandJob = null
        lockSecondTryJob?.cancel()
        lockSecondTryJob = null
        lockSecondTry = null
        selectionGeneration++
        invalidateReads()
        stopPollingLoop()
        wakeJob?.cancel()
        wakeJob = null
        vehicleListJob?.cancel()
        vehicleListJob = null
        fastPollWindowJob?.cancel()
        rateLimitBackoffJob?.cancel()
        clearExpectedChanges()
        discardSeatDraft()
        endSignalCooldown()
        stopFastPollUntil("signed out")
        awaitingPostCommandPoll = false
        errorHeldUntilMs = Long.MIN_VALUE
        freshnessJob?.cancel()
        selectorReadAt = null
        emptyListReads = 0
        lastFetchSuccessAtMs = null
        lastListSuccessAtMs = null
        consecutivePollFailures = 0
        autoWakeAttempts = 0
        wakeFailuresInARow = 0
        wakeHoldReason = null
        passwordSignInAtMs = null
        lockCanary.disarm()
        reports.reset()
        resetWakeSettle()
        repository.logout()
        _uiState.value = GravityWatchUiState(
            isInteractive = _uiState.value.isInteractive,
            isAmbient = _uiState.value.isAmbient,
            selectedRegion = _uiState.value.selectedRegion,
            useFahrenheit = repository.isFahrenheitPreferred(),
            useMiles = repository.isMilesPreferred(),
            usePsi = repository.isPsiPreferred(),
            requireScreenLock = repository.isScreenLockRequired(),
            privateSurfaces = repository.privateSurfaces(),
            wakeOnOpen = repository.isWakeOnOpenEnabled(),
            diagnosticLog = repository.isDiagnosticLogEnabled()
        )
    }

    class Factory(
        private val repository: LucidVehicleRepository,
        private val isDeviceSecure: () -> Boolean = { true },
        private val wallClockMs: (() -> Long)? = null,
        private val lockCanary: LockCanary = NoLockCanary,
        private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() }
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GravityWatchViewModel(repository, isDeviceSecure, wallClockMs, lockCanary, elapsedRealtimeMs) as T
        }
    }
}
