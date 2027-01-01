package com.droid.lucidgravitywatch.ui

import android.os.SystemClock
import com.droid.lucidgravitywatch.tile.formatReadingTime
import java.util.TimeZone
import kotlinx.coroutines.delay
import com.droid.lucidgravitywatch.R
import com.droid.lucidgravitywatch.model.WindowPosition
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.viewmodel.CommandResult
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import com.droid.lucidgravitywatch.BuildConfig
import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.theme.CrimsonAlert
import com.droid.lucidgravitywatch.theme.LucidSilver
import com.droid.lucidgravitywatch.util.LogShareState
import com.droid.lucidgravitywatch.util.UnitDefaults
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Car details and settings, opened by tapping the battery level on the home screen: range,
 * odometer, doors, software and battery preconditioning, then units, the screen lock requirement
 * for opening commands, waking the car on open, and sign-out. Always reachable while signed in,
 * including when the car is asleep or the controls are frozen.
 */
@Composable
internal fun SettingsPage(
    uiState: GravityWatchUiState,
    onSetBatteryPrecon: (Boolean) -> Unit,
    onToggleTemperatureUnit: () -> Unit,
    onToggleDistanceUnit: () -> Unit,
    onTogglePressureUnit: () -> Unit = {},
    onToggleScreenLockRequired: () -> Unit,
    onTogglePrivacy: () -> Unit = {},
    onToggleWakeOnOpen: () -> Unit,
    onToggleDiagnosticLog: () -> Unit = {},
    logShare: LogShareState = LogShareState.Idle,
    onOpenLogPage: () -> Unit = {},
    onCloseLogPage: () -> Unit = {},
    onSendLogToPhone: () -> Unit = {},
    onWakeVehicle: () -> Unit = {},
    onLogout: () -> Unit
) {
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    // Open while "battery nearly empty: start preconditioning anyway?" is asked.
    var confirmLowBatteryPrecon by remember(uiState.promptEpoch, uiState.activeVehicle?.vehicleId) { mutableStateOf(false) }
    if (uiState.areControlsLocked) confirmLowBatteryPrecon = false

    Box(modifier = Modifier.fillMaxSize()) {
        ScrollablePage(title = stringResource(R.string.ui_details), uiState = uiState, testTag = "settings_page") {
            uiState.activeVehicle?.let { vehicle ->
                SectionLabel(stringResource(R.string.ui_car))
                InfoRow(stringResource(R.string.ui_vehicle), vehicle.nickname, "details_car")
                InfoRow(stringResource(R.string.ui_range), if (vehicle.hasBatteryReading) formatDistance(vehicle.remainingRangeKm, uiState.useMiles) else "--", "details_range")
                InfoRow(stringResource(R.string.ui_odometer), formatDistance(vehicle.odometerKm, uiState.useMiles), "details_odometer")
                InfoRow(stringResource(R.string.ui_battery_health), formatBatteryHealth(vehicle.batteryHealthPercent), "details_battery_health")
                if (vehicle.softwareVersion.isNotBlank()) {
                    InfoRow(stringResource(R.string.ui_software), vehicle.softwareVersion, "details_software")
                }
                InfoRow(stringResource(R.string.ui_doors), statusText(describeDoors(vehicle)), "details_doors")
                InfoRow(
                    stringResource(R.string.ui_windows),
                    if (vehicle.windowState == WindowState.CLOSED) stringResource(R.string.status_all_closed)
                    else vehicle.windowState.localizedLabel(),
                    "details_windows"
                )
                TelemetryRows(uiState, vehicle.lastUpdatedMs)
                SectionLabel(stringResource(R.string.window_position))
                val labels = listOf(R.string.window_fl, R.string.window_rl, R.string.window_fr, R.string.window_rr)
                for (index in listOf(0, 2, 1, 3)) {
                    val position = vehicle.windowPositions.getOrNull(index) ?: WindowPosition.UNKNOWN
                    val value = when (position) {
                        WindowPosition.UNKNOWN -> R.string.unknown
                        WindowPosition.OPEN -> R.string.fully_open
                        WindowPosition.CLOSED -> R.string.fully_closed
                        WindowPosition.VENTED -> R.string.vented
                        WindowPosition.PARTIAL -> R.string.part_open
                        WindowPosition.REVERSING -> R.string.reversed
                        WindowPosition.SHORT_DROP -> R.string.short_drop
                    }
                    InfoRow(stringResource(labels[index]), stringResource(value), "window_$index")
                }
                SectionLabel(stringResource(R.string.tire_pressure))
                InfoRow(stringResource(R.string.window_fl), formatTirePressure(vehicle.frontLeftTirePressureBar, uiState.usePsi), "tire_fl")
                InfoRow(stringResource(R.string.window_fr), formatTirePressure(vehicle.frontRightTirePressureBar, uiState.usePsi), "tire_fr")
                InfoRow(stringResource(R.string.window_rl), formatTirePressure(vehicle.rearLeftTirePressureBar, uiState.usePsi), "tire_rl")
                InfoRow(stringResource(R.string.window_rr), formatTirePressure(vehicle.rearRightTirePressureBar, uiState.usePsi), "tire_rr")
                if (vehicle.batteryPreconStatus != BatteryPreconStatus.UNAVAILABLE) {
                    val isPreconditioning = vehicle.batteryPreconStatus.isEnabled
                    ToggleRow(
                        label = stringResource(
                            if (isPreconditioning) R.string.ui_battery_preconditioning
                            else R.string.ui_battery_precondition
                        ),
                        isOn = isPreconditioning,
                        enabled = !uiState.areControlsLocked,
                        onClick = {
                            // Warming the battery draws on it: with the car nearly empty and not
                            // charging, that is asked about first. Stopping never is.
                            if (!isPreconditioning && GravityWatchViewModel.isBatteryNearlyEmpty(vehicle)) {
                                confirmLowBatteryPrecon = true
                            } else {
                                onSetBatteryPrecon(!isPreconditioning)
                            }
                        },
                        testTag = "details_battery_precon",
                        detail = stringResource(
                            if (isPreconditioning) R.string.ui_warming_the_battery_for_fast_charging
                            else R.string.ui_warms_the_battery_for_fast_charging
                        )
                    )
                }
                // Always there, whatever the car's last report says and whether or not it could
                // be read: the home screen offers "tap to wake" only for a car that reads as
                // asleep or silent, and a report can be wrong about that. What became of the
                // request is said here, where the tap was, and listed under "Recent" below.
                val wakeFailure = uiState.errorMessage?.takeIf { it.startsWith("Wake failed") }
                ToggleRow(
                    label = stringResource(R.string.ui_wake_car),
                    isOn = false,
                    showsState = false,
                    enabled = true,
                    onClick = onWakeVehicle,
                    testTag = "details_wake_car",
                    detail = when {
                        wakeFailure != null -> statusText(wakeFailure)
                        uiState.isWakeRequestUnderWay -> stringResource(R.string.status_waking_car)
                        else -> stringResource(R.string.ui_sends_one_wake_request)
                    }
                )
            }
            if (uiState.recentCommands.isNotEmpty()) {
                SectionLabel(stringResource(R.string.ui_recent))
                uiState.recentCommands.forEachIndexed { index, outcome ->
                    InfoRow(statusText(outcome.label), stringResource(when (outcome.result) {
                        CommandResult.ACCEPTED -> R.string.accepted
                        CommandResult.CONFIRMED -> R.string.confirmed
                        CommandResult.FAILED -> R.string.failed
                        CommandResult.UNCONFIRMED -> R.string.unconfirmed
                    }), "command_$index")
                }
            }
            SectionLabel(stringResource(R.string.ui_settings))
            ValueRow(
                label = stringResource(R.string.ui_temperature),
                value = if (uiState.useFahrenheit) "°F" else "°C",
                enabled = true,
                onClick = onToggleTemperatureUnit,
                testTag = "settings_temperature_unit"
            )
            ValueRow(
                label = stringResource(R.string.ui_distance),
                value = if (uiState.useMiles) "mi" else "km",
                enabled = true,
                onClick = onToggleDistanceUnit,
                testTag = "settings_distance_unit"
            )
            ValueRow(
                label = stringResource(R.string.ui_pressure),
                value = if (uiState.usePsi) "PSI" else "Bar",
                enabled = true,
                onClick = onTogglePressureUnit,
                testTag = "settings_pressure_unit"
            )
            ToggleRow(
                label = stringResource(R.string.ui_watch_lock_needed),
                isOn = uiState.requireScreenLock,
                enabled = true,
                onClick = onToggleScreenLockRequired,
                testTag = "settings_screen_lock",
                // A refusal to turn it off is said here, where the tap was: the page's status
                // line is at the top, out of sight from this row.
                detail = if (uiState.errorMessage == GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE) {
                    statusText(GravityWatchViewModel.LOCK_SETTING_NEEDS_SIGN_IN_MESSAGE)
                } else {
                    stringResource(R.string.ui_to_unlock_or_open_the_car)
                }
            )
            ToggleRow(
                label = stringResource(R.string.ui_wake_car_on_open),
                isOn = uiState.wakeOnOpen,
                enabled = true,
                onClick = onToggleWakeOnOpen,
                testTag = "settings_wake_on_open",
                detail = stringResource(
                    R.string.ui_off_tap_car_asleep_to_wake,
                    stringResource(R.string.status_car_asleep)
                )
            )
            ToggleRow(
                label = stringResource(R.string.privacy),
                isOn = uiState.privateSurfaces,
                enabled = true,
                onClick = onTogglePrivacy,
                testTag = "settings_privacy",
                detail = stringResource(R.string.privacy_detail)
            )
            // For tracking a problem down: off as the app ships. It records what the app does
            // and what the car reports to a file on the watch, and asks nothing more of either.
            ToggleRow(
                label = stringResource(R.string.ui_diagnostic_log),
                isOn = uiState.diagnosticLog,
                enabled = true,
                onClick = onToggleDiagnosticLog,
                testTag = "settings_diagnostic_log",
                detail = stringResource(R.string.ui_diagnostic_log_detail)
            )
            if (uiState.diagnosticLog) {
                // Two ways to get the log off the watch without a cable. What became of a tap is
                // said in the row, where the tap was.
                ToggleRow(
                    label = stringResource(R.string.ui_log_page),
                    isOn = false,
                    showsState = false,
                    enabled = logShare != LogShareState.FindingWifi,
                    onClick = onOpenLogPage,
                    testTag = "settings_log_page",
                    detail = stringResource(
                        when (logShare) {
                            LogShareState.FindingWifi -> R.string.ui_log_finding_wifi
                            LogShareState.NoWifi -> R.string.ui_log_no_wifi
                            else -> R.string.ui_log_page_detail
                        }
                    )
                )
                ToggleRow(
                    label = stringResource(R.string.ui_log_to_phone),
                    isOn = false,
                    showsState = false,
                    enabled = logShare != LogShareState.AskingPhone,
                    onClick = onSendLogToPhone,
                    testTag = "settings_log_to_phone",
                    detail = stringResource(
                        when (logShare) {
                            LogShareState.AskingPhone -> R.string.ui_log_asking_phone
                            LogShareState.OnPhone -> R.string.ui_log_on_phone
                            LogShareState.NoPhone -> R.string.ui_log_no_phone
                            LogShareState.NothingRecorded -> R.string.ui_log_nothing
                            else -> R.string.ui_log_to_phone_detail
                        }
                    )
                )
            }
            if (uiState.userEmail.isNotBlank()) {
                Text(
                    text = uiState.userEmail,
                    color = LucidSilver,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("settings_account")
                )
            }
            ToggleRow(
                label = stringResource(R.string.ui_sign_out),
                isOn = false,
                showsState = false,
                enabled = true,
                onClick = { confirmSignOut = true },
                testTag = "settings_sign_out",
                onColor = CrimsonAlert
            )
            Text(
                text = "Lucid Access ${BuildConfig.VERSION_NAME}",
                color = LucidSilver,
                fontSize = 9.sp,
                maxLines = 1,
                modifier = Modifier.padding(top = 4.dp)
            )
            Text(
                text = stringResource(R.string.about_notice),
                color = LucidSilver,
                fontSize = 8.5.sp,
                lineHeight = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    // The last thing on the page: kept clear of the round corner.
                    .testTag("settings_notice")
                    .padding(bottom = 16.dp)
                    .widthIn(max = 130.dp)
            )
        }
        uiState.activeVehicle?.takeIf { confirmLowBatteryPrecon }?.let { vehicle ->
            ConfirmationOverlay(
                vehicleName = vehicle.nickname,
                prompt = stringResource(R.string.ui_low_battery_start_prompt, vehicle.batteryPercent.roundToInt()),
                onCancel = { confirmLowBatteryPrecon = false },
                onConfirm = {
                    confirmLowBatteryPrecon = false
                    onSetBatteryPrecon(true)
                }
            )
        }
        (logShare as? LogShareState.PageOpen)?.let { open ->
            LogPageOverlay(address = open.address, onClose = onCloseLogPage)
        }
        if (confirmSignOut) {
            ConfirmationOverlay(
                prompt = stringResource(R.string.ui_sign_out_prompt),
                onCancel = { confirmSignOut = false },
                onConfirm = {
                    confirmSignOut = false
                    onLogout()
                }
            )
        }
    }
}

/** A distance the car reports in kilometres, in the user's unit. Zero or less means "no reading". */
internal fun formatDistance(km: Double, useMiles: Boolean): String {
    if (!km.isFinite() || km <= 0.0) return "--"
    val value = if (useMiles) km * UnitDefaults.KM_TO_MILES else km
    return "%,d %s".format(Locale.getDefault(), value.roundToLong(), if (useMiles) "mi" else "km")
}

/** Battery health percentage from the API; missing, < 20%, or > 110% displays "--". */
internal fun formatBatteryHealth(percent: Double): String {
    if (!percent.isFinite() || percent < 20.0 || percent > 110.0) return "--"
    return "%d%%".format(Locale.getDefault(), percent.roundToInt())
}

/** A tire pressure the car reports in bar, in the user's unit. Non-positive or non-finite means unknown. */
internal fun formatTirePressure(bar: Double, usePsi: Boolean): String {
    if (!bar.isFinite() || bar <= 0.0) return "--"
    return if (usePsi) {
        "%d PSI".format(Locale.getDefault(), (bar * UnitDefaults.BAR_TO_PSI).roundToInt())
    } else {
        "%.2f Bar".format(Locale.getDefault(), bar)
    }
}

/**
 * Which doors are open, front to back and left to right, or "All closed" when every door reports
 * closed. A door with no reading is not called closed: with none open and one unknown, "--".
 */
internal fun describeDoors(vehicle: GravityVehicleSnapshot): String {
    val doors = listOf(
        "FL" to vehicle.frontLeftDoor,
        "FR" to vehicle.frontRightDoor,
        "RL" to vehicle.rearLeftDoor,
        "RR" to vehicle.rearRightDoor
    )
    val open = doors.filter { it.second.isOpen }.map { it.first }
    return when {
        open.isNotEmpty() -> "Open: ${open.joinToString(" ")}"
        doors.all { it.second == DoorState.CLOSED } -> "All closed"
        else -> "--"
    }
}

/** [describeDoors] when at least one door reports open ("Open: FL RR"), else null. */
internal fun openDoorsText(vehicle: GravityVehicleSnapshot): String? {
    val doors = listOf(vehicle.frontLeftDoor, vehicle.frontRightDoor, vehicle.rearLeftDoor, vehicle.rearRightDoor)
    return if (doors.any { it.isOpen }) describeDoors(vehicle) else null
}

/**
 * A label and a value to read; not a control. On one line when both fit, else the value goes
 * under the label. In one line always, the label took what it needed and the value was cut to
 * what was left: "Opening Rear Trunk" left "…" of "Unconfirmed" on a small watch, and a longer
 * translated label left nothing.
 */
@Composable
internal fun InfoRow(label: String, value: String, testTag: String) {
    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.4.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
        content = {
            Text(
                text = label,
                color = LucidSilver,
                fontSize = 11.sp,
                lineHeight = 12.8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 12.8.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val labelText = measurables[0].measure(loose)
        val valueText = measurables[1].measure(loose)
        val width = constraints.maxWidth
        if (labelText.width + 8.dp.roundToPx() + valueText.width <= width) {
            val height = maxOf(19.2.sp.roundToPx(), labelText.height, valueText.height)
            layout(width, height) {
                labelText.placeRelative(0, (height - labelText.height) / 2)
                valueText.placeRelative(width - valueText.width, (height - valueText.height) / 2)
            }
        } else {
            layout(width, labelText.height + valueText.height) {
                labelText.placeRelative(0, 0)
                valueText.placeRelative(width - valueText.width, labelText.height)
            }
        }
    }
}

/** Lets the crown or bezel scroll [scrollState]. Takes the focus that rotary input goes to. */
@Composable
internal fun Modifier.rotaryScroll(scrollState: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    return this
        .onRotaryScrollEvent { event ->
            scope.launch { scrollState.scrollBy(event.verticalScrollPixels) }
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}

/**
 * A page that scrolls by touch or with the crown/bezel, with the page title and status line at
 * the top. Padded so its first and last rows clear the corners of a round screen.
 */
@Composable
internal fun ScrollablePage(
    title: String,
    uiState: GravityWatchUiState,
    testTag: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .rotaryScroll(scrollState)
            .verticalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 26.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PageTitle(title)
        PageStatusLine(uiState)
        content()
    }
}

/**
 * Compare the two clocks only with timestamps from their own clock domain. A report time is
 * Lucid's and "now" the watch's: a time up to a minute ahead is a watch clock that runs a little
 * behind, not a reading from the future, and counts as just made. Without that the age of a car
 * reporting every second flickered between "Unknown" and a few seconds.
 */
internal fun readingAge(now: Long, then: Long?): Long? =
    then?.takeIf { it >= 0L && it <= now + CLOCK_LEAD_ALLOWED_MS }?.let { maxOf(0L, now - it) / 1000L }

private const val CLOCK_LEAD_ALLOWED_MS = 60_000L

@Composable
private fun ageText(seconds: Long?): String = when {
    seconds == null -> stringResource(R.string.time_unknown)
    seconds < 60 -> stringResource(R.string.age_seconds, seconds)
    seconds < 3600 -> stringResource(R.string.age_minutes, seconds / 60)
    seconds < 86400 -> stringResource(R.string.age_hours, seconds / 3600)
    else -> stringResource(R.string.age_days, seconds / 86400)
}

@Composable
private fun TelemetryRows(state: GravityWatchUiState, reported: Long) {
    var tick by remember { androidx.compose.runtime.mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.isInteractive) {
        while (state.isInteractive) {
            tick = SystemClock.elapsedRealtime()
            delay(5_000L)
        }
    }
    val now = System.currentTimeMillis()
    val reportAge = readingAge(now, reported.takeIf { it > 0 })
    val timestamp = remember(reported, now / 60_000L) {
        if (reported > 0) formatReadingTime(reported, now, Locale.getDefault(), TimeZone.getDefault()) else "--"
    }
    InfoRow(stringResource(R.string.report_time), timestamp, "report_time")
    // On a dimmed screen these rows are not refreshed: an age would stand still and understate
    // itself for as long as the screen stays up. The report's time of day above is kept.
    val watched = !state.isAmbient
    InfoRow(stringResource(R.string.report_age), if (watched) ageText(reportAge) else "--", "report_age")
    val cloudAge = readingAge(maxOf(tick, SystemClock.elapsedRealtime()), state.readAtElapsedMs)
    InfoRow(stringResource(R.string.read_age),
        if (state.hasFreshTelemetry && watched) ageText(cloudAge) else stringResource(R.string.old_data),
        "read_age")
}
