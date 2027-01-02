package com.droid.lucidgravitywatch.ui

import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.app.Activity
import android.app.RemoteInput
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import com.droid.lucidgravitywatch.util.LogShare
import com.droid.lucidgravitywatch.util.LogShareState
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.droid.lucidgravitywatch.R
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.ClimateSeat
import com.droid.lucidgravitywatch.model.SeatClimateKind
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.theme.AuroraGreen
import com.droid.lucidgravitywatch.theme.CrimsonAlert
import com.droid.lucidgravitywatch.theme.CryoBlue
import com.droid.lucidgravitywatch.theme.EurekaGold
import com.droid.lucidgravitywatch.theme.LucidPlatinum
import com.droid.lucidgravitywatch.theme.LucidSilver
import com.droid.lucidgravitywatch.theme.ObsidianBlack
import com.droid.lucidgravitywatch.theme.StealthBorder
import com.droid.lucidgravitywatch.theme.StealthCard
import com.droid.lucidgravitywatch.theme.StealthSurface
import com.droid.lucidgravitywatch.theme.ThermalAmber
import com.droid.lucidgravitywatch.viewmodel.CommandFeedback
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel
import com.droid.lucidgravitywatch.viewmodel.WatchPage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The system vibration pattern for [feedback]; Android 10 and lower have no confirm/reject. */
@SuppressLint("InlinedApi") // CONFIRM and REJECT are only returned when sdkInt is 30 or higher
internal fun hapticConstantFor(feedback: CommandFeedback, sdkInt: Int = Build.VERSION.SDK_INT): Int = when {
    sdkInt < Build.VERSION_CODES.R ->
        if (feedback == CommandFeedback.CONFIRMED) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS
    feedback == CommandFeedback.CONFIRMED -> HapticFeedbackConstants.CONFIRM
    else -> HapticFeedbackConstants.REJECT
}

/**
 * A command that waits for the car keeps the screen on until the car has answered or the wait is
 * over. Left to itself the watch dims after some seconds and stops the app soon after: the wait
 * then stood still, "not confirmed" was said minutes later or not at all, and a lock that the
 * car never got could not be sent a second time (see the view model's sendLockAgainIfLost).
 * The time limit is for a wait that should fail to end.
 */
@Composable
internal fun CommandScreenHold(awaitingCar: Boolean) {
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(awaitingCar) {
        held = awaitingCar
        if (awaitingCar) {
            delay(GravityWatchViewModel.COMMAND_SCREEN_ON_MAX_MS)
            held = false
        }
    }
    if (held) KeepScreenOn()
}

@Composable
fun GravityWatchApp(viewModel: GravityWatchViewModel, logShare: LogShare? = null) {
    val uiState by viewModel.uiState.collectAsState()
    // The hand-over of the diagnostic log is the watch's business, not the car's: it does not
    // pass through the view model.
    val logShareState by (logShare?.state ?: remember { MutableStateFlow(LogShareState.Idle) }).collectAsState()
    CommandScreenHold(awaitingCar = uiState.awaitingVehicleStateLabel != null)
    // A command's outcome can be felt: the wrist is usually down again before the car answers.
    val view = LocalView.current
    LaunchedEffect(viewModel, view) {
        viewModel.commandFeedback.collect { feedback ->
            view.performHapticFeedback(hapticConstantFor(feedback))
        }
    }
    GravityWatchScreen(
        uiState = uiState,
        onSelectRegion = viewModel::selectRegion,
        onLogin = viewModel::login,
        onRetryRestore = viewModel::retryRestore,
        onOpenPage = viewModel::openPage,
        onToggleTemperatureUnit = viewModel::toggleTemperatureUnit,
        onToggleDistanceUnit = viewModel::toggleDistanceUnit,
        onTogglePressureUnit = viewModel::togglePressureUnit,
        onToggleScreenLockRequired = viewModel::toggleScreenLockRequired,
        onTogglePrivacy = viewModel::togglePrivacy,
        onToggleWakeOnOpen = viewModel::toggleWakeOnOpen,
        onToggleDiagnosticLog = viewModel::toggleDiagnosticLog,
        logShare = logShareState,
        onOpenLogPage = { logShare?.openPage() },
        onCloseLogPage = { logShare?.close() },
        onSendLogToPhone = { logShare?.sendToPhone() },
        onToggleWatchBezelFrame = viewModel::toggleWatchBezelFrame,
        onRefresh = viewModel::refreshVehicles,
        onWakeVehicle = { viewModel.wakeVehicle() },
        onWakeVehicleFromDetails = { viewModel.wakeVehicle(fromDetails = true) },
        onSetLock = viewModel::setLock,
        onSetFrunkOpen = viewModel::setFrunkOpen,
        onSetRearTrunkOpen = viewModel::setRearTrunkOpen,
        onSetChargePortOpen = viewModel::setChargePortOpen,
        onSetClimate = viewModel::setClimate,
        onSetTargetTemperature = viewModel::setCabinTargetTemperature,
        onSetDefrost = viewModel::setDefrost,
        onSetMaxAc = viewModel::setMaxAc,
        onSetAllWindows = viewModel::setAllWindows,
        onTapSeat = viewModel::tapSeat,
        onTapSteeringWheel = viewModel::tapSteeringWheel,
        onSetBatteryPrecon = viewModel::setBatteryPreconditioning,
        onSetChargeLimit = viewModel::setChargeLimit,
        onSetChargeCurrentLimit = viewModel::setChargeCurrentLimit,
        onSetCharging = viewModel::setCharging,
        onFlashLights = viewModel::flashLights,
        onHonkHorn = viewModel::honkHorn,
        onSelectVehicle = viewModel::selectVehicle,
        onOpenVehicleSelector = viewModel::openVehicleSelector,
        onCancelVehicleSelection = viewModel::cancelVehicleSelection,
        onLogout = viewModel::logout
    )
}

@Composable
fun GravityWatchScreen(
    uiState: GravityWatchUiState,
    onSelectRegion: (LucidRegion) -> Unit,
    onLogin: (String, String, LucidRegion) -> Unit,
    onRetryRestore: () -> Unit = {},
    onOpenPage: (WatchPage) -> Unit = {},
    onToggleTemperatureUnit: () -> Unit = {},
    onToggleDistanceUnit: () -> Unit = {},
    onTogglePressureUnit: () -> Unit = {},
    onToggleScreenLockRequired: () -> Unit = {},
    onTogglePrivacy: () -> Unit = {},
    onToggleWakeOnOpen: () -> Unit = {},
    onToggleDiagnosticLog: () -> Unit = {},
    logShare: LogShareState = LogShareState.Idle,
    onOpenLogPage: () -> Unit = {},
    onCloseLogPage: () -> Unit = {},
    onSendLogToPhone: () -> Unit = {},
    onToggleWatchBezelFrame: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onWakeVehicle: () -> Unit = {},
    onWakeVehicleFromDetails: () -> Unit = {},
    onSetLock: (LockState) -> Unit = {},
    onSetFrunkOpen: (Boolean) -> Unit = {},
    onSetRearTrunkOpen: (Boolean) -> Unit = {},
    onSetChargePortOpen: (Boolean) -> Unit = {},
    onSetClimate: (Boolean) -> Unit = {},
    onSetTargetTemperature: (Double) -> Unit = {},
    onSetDefrost: (Boolean) -> Unit = {},
    onSetMaxAc: (Boolean) -> Unit = {},
    onSetAllWindows: (Boolean) -> Unit = {},
    onTapSeat: (ClimateSeat, SeatClimateKind) -> Unit = { _, _ -> },
    onTapSteeringWheel: () -> Unit = {},
    onSetBatteryPrecon: (Boolean) -> Unit = {},
    onSetChargeLimit: (Int) -> Unit = {},
    onSetChargeCurrentLimit: (Int) -> Unit = {},
    onSetCharging: (Boolean) -> Unit = {},
    onFlashLights: () -> Unit = {},
    onHonkHorn: () -> Unit = {},
    onSelectVehicle: (String) -> Unit = {},
    onOpenVehicleSelector: () -> Unit = {},
    onCancelVehicleSelection: () -> Unit = {},
    onLogout: () -> Unit = {}
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentAlignment = Alignment.Center
    ) {
        val isLargeDisplay = maxWidth > 320.dp && maxHeight > 320.dp
        var selectedWatchSizeDp by rememberSaveable { mutableIntStateOf(227) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isLargeDisplay) 16.dp else 0.dp,
                    vertical = if (isLargeDisplay) 6.dp else 0.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (isLargeDisplay) {
                HostCompanionTopBar(
                    uiState = uiState,
                    selectedWatchSizeDp = selectedWatchSizeDp,
                    onSelectWatchSizeDp = { selectedWatchSizeDp = it },
                    onToggleWatchBezelFrame = onToggleWatchBezelFrame,
                    onLogout = onLogout
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            val watchModifier = if (isLargeDisplay && uiState.watchBezelFrameEnabled) {
                Modifier
                    .size(selectedWatchSizeDp.dp)
                    .clip(CircleShape)
                    .background(StealthSurface)
                    .border(3.dp, StealthBorder, CircleShape)
            } else {
                Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxSize()
                    .background(ObsidianBlack)
            }

            Box(
                modifier = watchModifier,
                contentAlignment = Alignment.Center
            ) {
                val activeVehicle = uiState.activeVehicle

                if (uiState.isRestoringSession) {
                    CircularProgressIndicator(colors = progressColors())
                } else if (uiState.restoreUnavailable) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.ready_busy), color = Color.White, textAlign = TextAlign.Center)
                        SmallChipButton(stringResource(R.string.ready_retry), false, onRetryRestore, "restore_retry")
                    }
                } else if (!uiState.isAuthenticated) {
                    LucidWatchLoginView(
                        uiState = uiState,
                        onSelectRegion = onSelectRegion,
                        onLogin = onLogin
                    )
                } else if (uiState.needsVehicleSelection) {
                    VehicleSelectorView(
                        uiState = uiState,
                        onSelectVehicle = onSelectVehicle,
                        onCancel = onCancelVehicleSelection
                    )
                } else key(activeVehicle?.vehicleId) {
                    // A confirmation or edit belongs to the car that opened it.
                    val dashboard: @Composable () -> Unit = {
                        SimplifiedWatchDashboard(
                            uiState = uiState,
                            vehicle = activeVehicle,
                            onRefresh = onRefresh,
                            onWakeVehicle = onWakeVehicle,
                            onOpenVehicleSelector = onOpenVehicleSelector,
                            onSetFrunkOpen = onSetFrunkOpen,
                            onSetLock = onSetLock,
                            onSetRearTrunkOpen = onSetRearTrunkOpen,
                            onOpenPage = onOpenPage,
                            onLogout = onLogout
                        )
                    }
                    // Drill-down pages need a vehicle; without one the dashboard shows its
                    // stringResource(R.string.ui_contacting_cloud) state instead.
                    val page = if (activeVehicle == null) WatchPage.HOME else uiState.currentPage
                    val climatePage: @Composable () -> Unit = {
                        ClimatePage(
                            uiState = uiState,
                            vehicle = activeVehicle!!,
                            onSetClimate = onSetClimate,
                            onSetTargetTemperature = onSetTargetTemperature,
                            onSetDefrost = onSetDefrost,
                            onSetMaxAc = onSetMaxAc,
                            onSetAllWindows = onSetAllWindows,
                            onOpenPage = onOpenPage,
                            onToggleTemperatureUnit = onToggleTemperatureUnit
                        )
                    }
                    if (page == WatchPage.HOME) {
                        dashboard()
                    } else {
                        SwipeBackBox(
                            pageKey = page,
                            onBack = { onOpenPage(page.parent) },
                            background = if (page.parent == WatchPage.CLIMATE) climatePage else dashboard
                        ) {
                            when (page) {
                                WatchPage.CLIMATE -> climatePage()
                                WatchPage.SEAT_HEAT, WatchPage.SEAT_COOLING -> SeatClimatePage(
                                    uiState = uiState,
                                    vehicle = activeVehicle!!,
                                    kind = if (page == WatchPage.SEAT_HEAT) SeatClimateKind.HEAT else SeatClimateKind.COOL,
                                    onTapSeat = onTapSeat,
                                    onTapSteeringWheel = onTapSteeringWheel
                                )
                                WatchPage.CHARGING -> ChargingPage(
                                    uiState = uiState,
                                    vehicle = activeVehicle!!,
                                    onSetChargeLimit = onSetChargeLimit,
                                    onSetChargeCurrentLimit = onSetChargeCurrentLimit,
                                    onSetCharging = onSetCharging,
                                    onSetChargePortOpen = onSetChargePortOpen
                                )
                                WatchPage.FLONK -> FlonkPage(
                                    uiState = uiState,
                                    onHonkHorn = onHonkHorn,
                                    onFlashLights = onFlashLights
                                )
                                WatchPage.SETTINGS -> SettingsPage(
                                    uiState = uiState,
                                    onSetBatteryPrecon = onSetBatteryPrecon,
                                    onToggleTemperatureUnit = onToggleTemperatureUnit,
                                    onToggleDistanceUnit = onToggleDistanceUnit,
                                    onTogglePressureUnit = onTogglePressureUnit,
                                    onToggleScreenLockRequired = onToggleScreenLockRequired,
                                    onTogglePrivacy = onTogglePrivacy,
                                    onToggleWakeOnOpen = onToggleWakeOnOpen,
                                    onToggleDiagnosticLog = onToggleDiagnosticLog,
                                    logShare = logShare,
                                    onOpenLogPage = onOpenLogPage,
                                    onCloseLogPage = onCloseLogPage,
                                    onSendLogToPhone = onSendLogToPhone,
                                    onWakeVehicle = onWakeVehicleFromDetails,
                                    onLogout = onLogout
                                )
                                WatchPage.HOME -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostCompanionTopBar(
    uiState: GravityWatchUiState,
    selectedWatchSizeDp: Int,
    onSelectWatchSizeDp: (Int) -> Unit,
    onToggleWatchBezelFrame: () -> Unit,
    onLogout: () -> Unit
) {
    Row(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(StealthCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Watch,
                contentDescription = null,
                tint = EurekaGold,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "LUCID ACCESS",
                color = LucidPlatinum,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (uiState.watchBezelFrameEnabled) {
                SmallChipButton(
                    label = stringResource(R.string.ui_small),
                    active = selectedWatchSizeDp == 192,
                    onClick = { onSelectWatchSizeDp(192) },
                    testTag = "watch_size_small_button"
                )
                SmallChipButton(
                    label = stringResource(R.string.ui_medium),
                    active = selectedWatchSizeDp == 213,
                    onClick = { onSelectWatchSizeDp(213) },
                    testTag = "watch_size_medium_button"
                )
                SmallChipButton(
                    label = stringResource(R.string.ui_large),
                    active = selectedWatchSizeDp == 227,
                    onClick = { onSelectWatchSizeDp(227) },
                    testTag = "watch_size_large_button"
                )
            }
            SmallChipButton(
                label = if (uiState.watchBezelFrameEnabled) stringResource(R.string.ui_round_watch) else stringResource(R.string.ui_expanded),
                active = uiState.watchBezelFrameEnabled,
                onClick = onToggleWatchBezelFrame,
                testTag = "bezel_toggle_button"
            )
            if (uiState.isAuthenticated) {
                SmallChipButton(
                    label = stringResource(R.string.ui_sign_out),
                    active = false,
                    onClick = onLogout,
                    testTag = "vehicle_logout_button"
                )
            }
        }
    }
}

@Composable
private fun LucidWatchLoginView(
    uiState: GravityWatchUiState,
    onSelectRegion: (LucidRegion) -> Unit,
    onLogin: (String, String, LucidRegion) -> Unit
) {
    var email by rememberSaveable { mutableStateOf("") }
    var isPasswordStep by rememberSaveable { mutableStateOf(false) }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }

    val backToEmail = {
        localError = null
        isPasswordStep = false
    }
    if (isPasswordStep) {
        // Swipe right (or back) on the password step returns to email entry.
        SwipeBackBox(
            pageKey = "login_password",
            onBack = backToEmail,
            background = {
                LoginForm(uiState, false, email, localError, onSelectRegion, {}, {}, {}, scrollsWithCrown = false)
            }
        ) {
            LoginForm(
                uiState = uiState,
                showPassword = true,
                email = email,
                localError = localError,
                onSelectRegion = onSelectRegion,
                onEmailEntered = {},
                onPasswordEntered = { entered ->
                    val password = entered.replace("\n", "")
                    if (!uiState.isLoading) {
                        if (password.isEmpty()) {
                            localError = "Enter your Lucid account password"
                        } else {
                            localError = null
                            onLogin(email.trim(), password, uiState.selectedRegion)
                        }
                    }
                },
                onEditEmail = backToEmail
            )
        }
    } else {
        LoginForm(
            uiState = uiState,
            showPassword = false,
            email = email,
            localError = localError,
            onSelectRegion = onSelectRegion,
            onEmailEntered = { entered ->
                email = entered.trim()
                if (email.isBlank()) {
                    localError = "Enter your Lucid account email"
                } else {
                    localError = null
                    isPasswordStep = true
                }
            },
            onPasswordEntered = {},
            onEditEmail = {}
        )
    }
}

/** One step of sign-in: email entry, or password entry for the email shown above it. */
@Composable
private fun LoginForm(
    uiState: GravityWatchUiState,
    showPassword: Boolean,
    email: String,
    localError: String?,
    onSelectRegion: (LucidRegion) -> Unit,
    onEmailEntered: (String) -> Unit,
    onPasswordEntered: (String) -> Unit,
    onEditEmail: () -> Unit,
    /** False for the copy drawn behind a swipe: only the page in front takes the crown. */
    scrollsWithCrown: Boolean = true
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            // On a small screen the notice is below the fold: the crown or bezel reaches it too.
            .then(if (scrollsWithCrown) Modifier.rotaryScroll(scrollState) else Modifier)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "LUCID ACCESS",
            color = EurekaGold,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.6.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LucidRegion.entries.forEach { region ->
                SmallChipButton(
                    label = region.code.uppercase(),
                    active = uiState.selectedRegion == region,
                    onClick = { onSelectRegion(region) },
                    testTag = "region_${region.code}"
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (!showPassword) {
            // Wear keyboards run full-screen; a phone-style TextField loses sync with them,
            // so text entry goes through the system RemoteInput activity instead.
            WatchTextEntryField(
                label = stringResource(R.string.ui_lucid_account_email),
                value = email,
                inputKey = LOGIN_EMAIL_INPUT_KEY,
                testTag = "login_email_input",
                onValueEntered = onEmailEntered
            )

            val displayedError = localError ?: uiState.errorMessage
            if (!displayedError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusText(displayedError),
                    color = CrimsonAlert,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("login_error_text")
                )
            }
        } else {
            Text(
                text = email,
                color = LucidSilver,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable(onClick = onEditEmail)
                    .padding(bottom = 4.dp)
                    .testTag("login_email_summary")
            )
            WatchTextEntryField(
                label = stringResource(R.string.ui_lucid_account_password),
                value = if (uiState.isLoading) stringResource(R.string.ui_signing_in) else "",
                inputKey = LOGIN_PASSWORD_INPUT_KEY,
                enabled = !uiState.isLoading,
                testTag = "login_password_input",
                onValueEntered = onPasswordEntered
            )

            if (uiState.isLoading) {
                Spacer(modifier = Modifier.height(6.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    colors = progressColors(),
                    strokeWidth = 2.dp
                )
            }

            val displayedError = localError ?: uiState.errorMessage
            if (!displayedError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusText(displayedError),
                    color = CrimsonAlert,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("login_error_text")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.sign_in_notice),
            color = LucidSilver,
            fontSize = 8.5.sp,
            lineHeight = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                // Room below, so the last line can be scrolled clear of the round corner when an
                // error message has pushed the notice down.
                .testTag("login_notice")
                .padding(bottom = 30.dp)
                .widthIn(max = 150.dp)
        )
    }
}

/**
 * This text size with the system's text scaling limited to [maxScale]. For text inside fixed
 * geometry (the home dial, the pills): there larger text cannot reflow, it is cut or hidden.
 * Scrolling pages keep the full system text size.
 */
@Composable
internal fun TextUnit.atMostScaled(maxScale: Float): TextUnit {
    val density = LocalDensity.current
    if (density.fontScale <= maxScale) return this
    // Through pixels, not by dividing: Android scales large text less than small text.
    val limitPx = value * density.density * maxScale
    val size = this
    return with(density) { if (size.toPx() <= limitPx) size else limitPx.toSp() }
}

/** Shown before sign-in, so nobody signs in without having been told. See the README Disclaimer. */
internal const val SIGN_IN_NOTICE =
    "Unofficial app, not affiliated with Lucid. No warranty. By signing in you accept that you use it at your own risk."

/** The same notice for the Details page, where it stays readable after sign-in. */
internal const val ABOUT_NOTICE =
    "Unofficial app, not affiliated with Lucid. Provided as is, with no warranty. You use it at your own risk."

internal const val LOGIN_EMAIL_INPUT_KEY = "lucid_login_email"
internal const val LOGIN_PASSWORD_INPUT_KEY = "lucid_login_password"

@Composable
private fun WatchTextEntryField(
    label: String,
    value: String,
    inputKey: String,
    enabled: Boolean = true,
    testTag: String,
    onValueEntered: (String) -> Unit
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val entered = result.data
            ?.let { RemoteInput.getResultsFromIntent(it) }
            ?.getCharSequence(inputKey)
            ?.toString()
        if (result.resultCode == Activity.RESULT_OK && entered != null) {
            onValueEntered(entered)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, StealthBorder, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) {
                val remoteInput = RemoteInput.Builder(inputKey)
                    .setLabel(label)
                    .wearableExtender {
                        setEmojisAllowed(false)
                        setInputActionType(EditorInfo.IME_ACTION_DONE)
                    }
                    .build()
                val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(remoteInput))
                // The password is typed there: only the watch's own text entry screen gets it.
                launcher.launch(intent.onlyForSystemTextEntry(context))
            }
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag)
    ) {
        Text(text = label, color = LucidSilver, fontSize = 10.sp)
        Text(
            text = value.ifEmpty { stringResource(R.string.ui_tap_to_enter) },
            color = if (value.isEmpty()) LucidSilver else LucidPlatinum,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * What the user is being asked to confirm. Each value names the exact command, so "Yes" always
 * sends what the question said, even if the car's state changes while it is on screen.
 */
private enum class PendingConfirmationAction(val prompt: Int, val opens: Boolean) {
    OPEN_FRUNK(R.string.open_frunk, opens = true),
    CLOSE_FRUNK(R.string.close_frunk, opens = false),
    UNLOCK(R.string.unlock, opens = true),
    OPEN_TRUNK(R.string.open_trunk, opens = true),
    CLOSE_TRUNK(R.string.close_trunk, opens = false)
}

/**
 * Simplified Wear OS dashboard:
 * - Current charge level (%) and vehicle nickname at the top
 * - First row of three icon buttons:
 *   1. Frunk
 *   2. Door Lock/Unlock (displaying current Locked / Unlocked state)
 *   3. Trunk
 * - Bottom row of three smaller buttons that open the drill-down pages:
 *   Climate, Charging and Flonk (flash lights / honk horn)
 */
@Composable
private fun SimplifiedWatchDashboard(
    uiState: GravityWatchUiState,
    vehicle: GravityVehicleSnapshot?,
    onRefresh: () -> Unit,
    onWakeVehicle: () -> Unit,
    onOpenVehicleSelector: () -> Unit,
    onSetFrunkOpen: (Boolean) -> Unit,
    onSetLock: (LockState) -> Unit,
    onSetRearTrunkOpen: (Boolean) -> Unit,
    onOpenPage: (WatchPage) -> Unit,
    onLogout: () -> Unit
) {
    if (vehicle == null) {
        var showEmptyActions by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(5_000L)
            showEmptyActions = true
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Say why there is no car to show: the fetch failed, the account has none, or it is
            // still being fetched.
            val failure = uiState.errorMessage
            val noCar = failure == null && uiState.hasFreshTelemetry && uiState.vehicles.isEmpty() &&
                !uiState.isLoading
            Text(
                text = failure?.let { statusText(it) }
                    ?: if (noCar) stringResource(R.string.ui_no_car_on_this_lucid_account) else stringResource(R.string.ui_contacting_cloud),
                color = if (failure != null && !uiState.isRateLimited) CrimsonAlert else LucidSilver,
                fontSize = 13.2.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("empty_status_text")
            )
            if (showEmptyActions || failure != null || noCar) {
                Spacer(modifier = Modifier.height(10.dp))
                SideBySideOrStacked(gap = 8.dp) {
                    SmallChipButton(
                        label = stringResource(R.string.ui_refresh),
                        active = true,
                        onClick = onRefresh,
                        testTag = "empty_refresh_button",
                        activeColor = Color.White
                    )
                    SmallChipButton(stringResource(R.string.ui_sign_out), false, onLogout, "empty_logout_button")
                }
            }
        }
        return
    }

    // Not saved state, and gone when the watch is no longer looked at: a question left open must
    // not be there for whoever raises the wrist next, or after the app was restarted.
    var pendingConfirmation by remember(uiState.promptEpoch) { mutableStateOf<PendingConfirmationAction?>(null) }

    val isLocked = vehicle.lockState == LockState.LOCKED
    val chargePercent = vehicle.batteryPercent.roundToInt().coerceIn(0, 100)
    val isCharging = vehicle.chargeState.isActivelyCharging
    // Controls stay frozen until the car is awake, its state is confirmed by Lucid Cloud,
    // and both frunk and trunk have reported known states.
    val controlsLockedReason = uiState.controlsLockedReason
    val hatchesUnknown = uiState.hatchesUnknown
    val controlsEnabled = controlsLockedReason == null && !hatchesUnknown
    // Held for the hatches alone: the status line says so (see GravityWatchUiState.hatchesUnknown).
    val hatchesReason = GravityWatchViewModel.READING_CAR_MESSAGE.takeIf { hatchesUnknown && controlsLockedReason == null }
    // The car is being driven, or has gone silent and may be: nothing that opens it is offered.
    val drivingHazard = uiState.drivingHazardReason
    val mayOpen = controlsEnabled && drivingHazard == null
    if (pendingConfirmation != null && (!controlsEnabled || (!mayOpen && pendingConfirmation?.opens == true))) {
        // Also a question asked while the car stood still: it must not be answered once it moves.
        pendingConfirmation = null
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp)
    ) {
        val twentyPixelsInDp = with(LocalDensity.current) { 20f.toDp() }
        val topHeaderPadding = maxHeight * 0.05f
        // The dial is fixed geometry. On a 192 dp screen there are about 21 dp between the charge
        // level and the buttons, so text there may not grow, and a two-line error is set smaller.
        val shortScreen = maxHeight < 210.dp
        val dialTextScale = if (shortScreen) 1f else 1.1f

        val batteryIconTint = if (!vehicle.hasBatteryReading) {
            LucidSilver
        } else {
            batteryLevelColor(chargePercent)
        }
        val powerColor = mainScreenChargingPowerColor(vehicle)
        val boltTint = if (vehicle.chargeState == ChargeState.EVSE_NOT_READY) {
            CrimsonAlert
        } else {
            powerColor
        }

        // The demo looks like the real thing and its commands "work": say that it is not, at
        // the very top, whatever else the screen shows.
        if (uiState.isDemoSession) {
            Text(
                text = stringResource(R.string.demo_marker),
                color = ThermalAmber,
                fontSize = 8.sp.atMostScaled(1f),
                lineHeight = 8.sp.atMostScaled(1f),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 2.dp)
                    .testTag("demo_marker")
            )
        }

        // Top Section: Current Charge Level & Vehicle Name moved down by 5% of screen vertical height
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topHeaderPadding)
                .testTag("charge_level_header")
        ) {
            // Tapping the battery level opens the details page (car details, units, sign-out). It is a plain tap target
            // rather than Modifier.clickable so the readouts inside stay separate nodes, and it
            // works whatever state the car or the controls are in.
            val settingsLabel = stringResource(R.string.ready_settings)
            val openSettings by rememberUpdatedState { onOpenPage(WatchPage.SETTINGS) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .pointerInput(Unit) { detectTapGestures(onTap = { openSettings() }) }
                    .semantics {
                        role = Role.Button
                        onClick(label = settingsLabel) {
                            openSettings()
                            true
                        }
                    }
                    .testTag("settings_entry")
            ) {
                Icon(
                    imageVector = if (isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryFull,
                    contentDescription = stringResource(R.string.ui_battery_charge),
                    tint = batteryIconTint,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("battery_status_icon")
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (vehicle.hasBatteryReading) "$chargePercent%" else "--",
                    color = Color.White,
                    fontSize = 28.8.sp.atMostScaled(dialTextScale),
                    lineHeight = 28.8.sp.atMostScaled(dialTextScale),
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.testTag("charge_level_text")
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = LucidSilver,
                    modifier = Modifier.size(14.dp)
                )
            }
            val showChargingPower = vehicle.chargeState.isCablePluggedIn ||
                vehicle.chargeRateKw > 0.1 ||
                vehicle.chargeRateKw < -0.1
            // A door left open has no sign of its own here (the frunk and the trunk have their
            // rings), and the lock icon alone would pass for a car that is shut. It is said on
            // this line when there is nothing more pressing to say, in place of the charging
            // power or the car's name.
            val openDoors = openDoorsText(vehicle)
            val statusLine = uiState.errorMessage ?: controlsLockedReason ?: drivingHazard ?: hatchesReason ?: openDoors
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (statusLine == null && showChargingPower) {
                    Modifier.padding(top = 3.dp)
                } else {
                    Modifier
                }
            ) {
                if (uiState.hasMultipleVehicles) {
                    SwapVehicleButton(onClick = onOpenVehicleSelector)
                    Spacer(modifier = Modifier.width(4.dp))
                }
                if (statusLine != null) {
                    val wakingSilent = statusLine == GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE &&
                        uiState.isWakingVehicle
                    val displayStatus = if (wakingSilent) "Waking car…" else statusLine
                    // "Car asleep" or "No recent report" with nothing waking the car is a button: tap to wake it.
                    val offerWake = uiState.errorMessage == null &&
                        (controlsLockedReason != null || drivingHazard == GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE) &&
                        uiState.canWakeManually
                    // A car sleeps for hours, and its "asleep" line would keep an open door off
                    // this screen for as long: the doors get a line of their own above it.
                    val doorsAboveWake = openDoors.takeIf { offerWake }
                    val twoLines = uiState.errorMessage != null || doorsAboveWake != null ||
                        statusLine == GravityWatchViewModel.AMBIENT_MESSAGE ||
                        (offerWake && statusLine == GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE)
                    val smallError = shortScreen && twoLines
                    val wakeText = if (offerWake) stringResource(R.string.tap_wake, statusText(displayStatus)) else null
                    Text(
                        text = when {
                            wakeText == null -> statusText(displayStatus)
                            doorsAboveWake != null -> statusText(doorsAboveWake) + "\n" + wakeText
                            else -> wakeText
                        },
                        color = if (uiState.errorMessage != null && !uiState.isRateLimited) {
                            CrimsonAlert
                        } else {
                            Color(0xFFFFEA00)
                        },
                        fontSize = (if (smallError) 9.5.sp else 11.sp).atMostScaled(dialTextScale),
                        lineHeight = (if (smallError) 9.5.sp else 12.sp).atMostScaled(dialTextScale),
                        fontWeight = FontWeight.SemiBold,
                        // An error needs its cause, which is at the end: give it a second line.
                        maxLines = if (twoLines) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .offset(y = if (smallError) (-2).dp else 2.dp)
                            .widthIn(max = 150.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .then(
                                if (offerWake) {
                                    Modifier.clickable(onClickLabel = stringResource(R.string.ui_wake_car), onClick = onWakeVehicle)
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("vehicle_status_text")
                    )
                } else if (showChargingPower) {
                    if (uiState.hasMultipleVehicles) {
                        Text(
                            vehicle.nickname, color = LucidSilver, fontSize = 10.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 44.dp).clickable(onClick = onOpenVehicleSelector)
                                .testTag("charging_vehicle")
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.offset(y = 1.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = stringResource(R.string.ui_charging_power),
                            tint = boltTint,
                            modifier = Modifier
                                .size(16.8.dp)
                                .testTag("charging_bolt_icon")
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = localizedChargingPower(vehicle),
                            color = powerColor,
                            fontSize = 12.sp.atMostScaled(dialTextScale),
                            lineHeight = 12.sp.atMostScaled(dialTextScale),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .offset(y = 1.dp)
                                .testTag("vehicle_nickname_text")
                        )
                    }
                } else {
                    Text(
                        text = vehicle.nickname.uppercase(),
                        color = LucidSilver,
                        fontSize = 12.sp.atMostScaled(dialTextScale),
                        lineHeight = 12.sp.atMostScaled(dialTextScale),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .offset(y = 2.dp)
                            .then(
                                if (uiState.hasMultipleVehicles) {
                                    Modifier.clickable(
                                        onClickLabel = stringResource(R.string.ui_choose_vehicle),
                                        role = Role.Button,
                                        onClick = onOpenVehicleSelector
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("vehicle_nickname_text")
                    )
                }
            }
        }

        // Middle Section: Three Icon Buttons (Frunk, Door Lock/Unlock, Trunk) - 10% smaller, shifted up 2dp from center
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-2).dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Frunk Icon Button (matches lock/unlock icon color/line weight and yellow ring when open; original when closed)
            ControlIconButton(
                drawableRes = frunkIconRes(vehicle.model, vehicle.frunkState.isOpen),
                contentDesc = if (vehicle.frunkState == DoorState.UNKNOWN) stringResource(R.string.ready_unknown_frunk)
                    else if (vehicle.frunkState.isOpen) stringResource(R.string.ui_frunk_open_tap_to_close) else stringResource(R.string.ui_frunk_closed_tap_to_open),
                isActive = vehicle.frunkState.isOpen,
                isPrimaryCenter = false,
                activeColor = Color(0xFFFFEA00),
                onClick = {
                    pendingConfirmation = if (vehicle.frunkState.isOpen) {
                        PendingConfirmationAction.CLOSE_FRUNK
                    } else {
                        PendingConfirmationAction.OPEN_FRUNK
                    }
                },
                enabled = (if (vehicle.frunkState.isOpen) controlsEnabled else mayOpen) && vehicle.frunkState != DoorState.UNKNOWN,
                testTag = "overview_frunk_button"
            )

            // 2. Door Lock / Unlock Icon Button (yellow ring when unlocked, blank ring when locked)
            ControlIconButton(
                drawableRes = if (isLocked) R.drawable.lock_24px else R.drawable.lock_open_24px,
                unknown = vehicle.lockState == LockState.UNKNOWN,
                contentDesc = if (vehicle.lockState == LockState.UNKNOWN) stringResource(R.string.ready_unknown_lock)
                    // "Locked" is not the whole story while a door, the frunk or the trunk is open.
                    else if (isLocked) stringResource(R.string.ui_doors_locked_tap_to_unlock) +
                        (vehicle.openClosuresText?.let { ". " + statusText(it) } ?: "")
                    else stringResource(R.string.ui_doors_unlocked_tap_to_lock),
                isActive = !isLocked,
                isPrimaryCenter = true,
                activeColor = Color(0xFFFFEA00),
                inactiveColor = Color.Transparent,
                onClick = {
                    // Locking is a single tap; unlocking asks first to avoid accidental unlocks.
                    // With no reading of the lock ("?") a tap locks: that can only make the car safer.
                    if (isLocked) pendingConfirmation = PendingConfirmationAction.UNLOCK else onSetLock(LockState.LOCKED)
                },
                // Unlocking waits for the frunk and the trunk to be known, like all that opens
                // the car. Locking does not: it needs neither, it can only make the car safer,
                // and a car that has just woken is most often one somebody wants to lock.
                enabled = (if (isLocked) mayOpen else controlsLockedReason == null) && !vehicle.isInMotion,
                testTag = "primary_lock_toggle_button"
            )

            // 3. Trunk Icon Button (matches lock/unlock icon color/line weight and yellow ring when open; original when closed)
            ControlIconButton(
                drawableRes = trunkIconRes(vehicle.model, vehicle.rearTrunkState.isOpen),
                contentDesc = if (vehicle.rearTrunkState == DoorState.UNKNOWN) stringResource(R.string.ready_unknown_trunk)
                    else if (vehicle.rearTrunkState.isOpen) stringResource(R.string.ui_trunk_open_tap_to_close) else stringResource(R.string.ui_trunk_closed_tap_to_open),
                isActive = vehicle.rearTrunkState.isOpen,
                isPrimaryCenter = false,
                activeColor = Color(0xFFFFEA00),
                onClick = {
                    pendingConfirmation = if (vehicle.rearTrunkState.isOpen) {
                        PendingConfirmationAction.CLOSE_TRUNK
                    } else {
                        PendingConfirmationAction.OPEN_TRUNK
                    }
                },
                enabled = (if (vehicle.rearTrunkState.isOpen) controlsEnabled else mayOpen) && vehicle.rearTrunkState != DoorState.UNKNOWN,
                testTag = "overview_trunk_button"
            )
        }

        // Bottom row: drill-down pages. The outer buttons sit a little higher so the row follows
        // the curve of a round screen.
        val interiorTempC = vehicle.interiorTempCelsius
        val climateTempText = if (interiorTempC.isNaN()) {
            "--°"
        } else if (uiState.useFahrenheit) {
            "${(interiorTempC * 9.0 / 5.0 + 32.0).roundToInt()}°"
        } else {
            "${interiorTempC.roundToInt()}°"
        }
        val climateTempColor = temperatureDisplayColor(interiorTempC, uiState.useFahrenheit)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 4.dp + twentyPixelsInDp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.Bottom
        ) {
            val isChargePortOpen = vehicle.chargePortState.isOpen
            val isWakingCar = isMainScreenWakingCar(uiState)
            val previousChargingRingVisible = remember(vehicle.vehicleId) { booleanArrayOf(false) }
            val chargingRingVisible = resolveChargingButtonRingVisible(
                previouslyVisible = previousChargingRingVisible[0],
                isChargePortOpen = isChargePortOpen,
                isWakingCar = isWakingCar
            )
            SideEffect {
                previousChargingRingVisible[0] = chargingRingVisible
            }
            DrilldownNavButton(
                icon = R.drawable.nav_ev_station_24px,
                contentDesc = stringResource(R.string.ui_charging),
                isActive = chargingRingVisible,
                activeColor = powerColor,
                onClick = { onOpenPage(WatchPage.CHARGING) },
                enabled = controlsEnabled,
                testTag = "nav_charging_button",
                modifier = Modifier.padding(bottom = 10.dp)
            )
            ClimateTempNavButton(
                temperatureText = climateTempText,
                temperatureColor = climateTempColor,
                isActive = vehicle.hvacPower.isActive,
                activeColor = AuroraGreen,
                onClick = { onOpenPage(WatchPage.CLIMATE) },
                enabled = controlsEnabled,
                testTag = "nav_climate_button"
            )
            DrilldownNavButton(
                icon = R.drawable.nav_campaign_24px,
                contentDesc = stringResource(R.string.ui_flash_and_honk),
                isActive = false,
                activeColor = EurekaGold,
                onClick = { onOpenPage(WatchPage.FLONK) },
                enabled = controlsEnabled && !vehicle.isInMotion,
                testTag = "nav_flonk_button",
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }

        // Small yellow dot at the very bottom center of the watch screen while polling in Interactive power state
        if (uiState.isInteractive && uiState.isPolling) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFFEA00))
                    .spokenLabel(stringResource(R.string.ready_poll))
                    .testTag("polling_indicator_dot")
            )
        }

        // Confirmation pop-up for Frunk, Unlock, and Trunk actions
        val activeConfirmation = pendingConfirmation
        if (activeConfirmation != null) {
            ConfirmationOverlay(
                vehicleName = vehicle.nickname,
                prompt = stringResource(activeConfirmation.prompt),
                onCancel = { pendingConfirmation = null },
                onConfirm = {
                    pendingConfirmation = null
                    when (activeConfirmation) {
                        PendingConfirmationAction.OPEN_FRUNK -> onSetFrunkOpen(true)
                        PendingConfirmationAction.CLOSE_FRUNK -> onSetFrunkOpen(false)
                        PendingConfirmationAction.UNLOCK -> onSetLock(LockState.UNLOCKED)
                        PendingConfirmationAction.OPEN_TRUNK -> onSetRearTrunkOpen(true)
                        PendingConfirmationAction.CLOSE_TRUNK -> onSetRearTrunkOpen(false)
                    }
                }
            )
        }
    }
}

/** Small round button on the home screen that opens a drill-down page. */
@Composable
private fun DrilldownNavButton(
    @DrawableRes icon: Int,
    contentDesc: String,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    key(isActive, enabled) {
        Box(
            modifier = modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color(0xFF181818))
                .border(if (isActive) 2.dp else 1.dp, if (isActive) activeColor else StealthBorder, CircleShape)
                .alpha(if (enabled) 1f else 0.35f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = contentDesc }
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = icon),
                contentDescription = null,
                tint = Color(0xFFB2B2B2),
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

internal const val UNKNOWN_SESSION_MINUTES_REMAINING = 65535

/**
 * True whenever the main screen is in a "Waking car…" state:
 * - actively waking a sleeping/unreachable car,
 * - waking a silent car ("No recent report"), or
 * - waiting for a newly woken car's initial placeholder reports to settle.
 */
internal fun isMainScreenWakingCar(uiState: GravityWatchUiState): Boolean =
    uiState.isWakeSettling ||
        (uiState.isWakingVehicle && (
            !uiState.isVehicleReachable ||
                uiState.drivingHazardReason == GravityWatchViewModel.NO_RECENT_REPORT_MESSAGE
            ))

/**
 * Determines whether the main-screen Charging button active ring should be visible.
 * While in the Waking Car state, the ring is not allowed to change from hidden to visible.
 */
internal fun resolveChargingButtonRingVisible(
    previouslyVisible: Boolean,
    isChargePortOpen: Boolean,
    isWakingCar: Boolean
): Boolean = if (isWakingCar) {
    previouslyVisible && isChargePortOpen
} else {
    isChargePortOpen
}

/**
 * Main-screen charging power color:
 * - [CryoBlue] when in V2X_mode (`READY_TO_DISCHARGE` or `DISCHARGING`)
 * - [AuroraGreen] when charging (`chargeRateKw > 0.1`)
 * - [LucidSilver] otherwise
 */
internal fun mainScreenChargingPowerColor(vehicle: GravityVehicleSnapshot): Color = when {
    vehicle.chargeState.isV2xMode -> CryoBlue
    vehicle.chargeRateKw > 0.1 -> AuroraGreen
    else -> LucidSilver
}

/**
 * Formats the main-screen charging power string:
 * - In V2X_mode (`READY_TO_DISCHARGE` or `DISCHARGING`) or negative charging power (`< -0.1 kW`):
 *   `"<kW> kW (V2X)"` (no time remaining)
 * - Non-discharging power (`> -0.1 kW`) with unknown time remaining (`== 65535`): `"<kW> kW · -- left"`
 * - Positive charging power (`> 0.1 kW`) with known time remaining (`!= 65535`):
 *   `"<kW> kW · Xh Ym left"` when hours > 0, or `"<kW> kW · Ym left"` when 0 hours remain (no leading zeros).
 * - Otherwise (e.g., 0 kW without 65535 sentinel): `"<kW> kW"`
 */
@Composable
private fun localizedChargingPower(vehicle: GravityVehicleSnapshot): String {
    val label = formatMainScreenChargingPower(vehicle)
    if (!label.endsWith(" left")) return label
    return label.substringBefore(" · ") + " · " +
        stringResource(R.string.time_left, label.substringAfter(" · ").removeSuffix(" left"))
}

internal fun formatMainScreenChargingPower(vehicle: GravityVehicleSnapshot): String {
    val powerText = vehicle.formatChargingPowerKw()
    val minutesRemaining = vehicle.sessionMinutesRemaining
    return when {
        vehicle.chargeState.isV2xMode || vehicle.chargeRateKw < -0.1 -> "$powerText (V2X)"
        vehicle.chargeRateKw > -0.1 && minutesRemaining == UNKNOWN_SESSION_MINUTES_REMAINING ->
            "$powerText · -- left"
        // 0 is "not reported" (the field was absent), as on the Charging page: no "0m left".
        vehicle.chargeRateKw > 0.1 && minutesRemaining > 0 -> {
            val clampedMinutes = minutesRemaining.coerceAtLeast(0)
            val hours = clampedMinutes / 60
            val minutes = clampedMinutes % 60
            if (hours > 0) {
                "$powerText · ${hours}h ${minutes}m left"
            } else {
                "$powerText · ${minutes}m left"
            }
        }
        else -> powerText
    }
}

/**
 * Temperature display color based on the active unit mode:
 * - CryoBlue: < 60°F or < 15°C
 * - White: >= 60°F / 15°C and < 85°F / 30°C
 * - ThermalAmber (orange): >= 85°F / 30°C and < 104°F / 40°C
 * - CrimsonAlert (red): >= 104°F / 40°C
 */
internal fun temperatureDisplayColor(celsius: Double, useFahrenheit: Boolean): Color {
    if (celsius.isNaN()) return Color.White
    return if (useFahrenheit) {
        val tempF = (celsius * 9.0 / 5.0 + 32.0).roundToInt()
        when {
            tempF < 60 -> CryoBlue
            tempF < 85 -> Color.White
            tempF < 104 -> ThermalAmber
            else -> CrimsonAlert
        }
    } else {
        val tempC = celsius.roundToInt()
        when {
            tempC < 15 -> CryoBlue
            tempC < 30 -> Color.White
            tempC < 40 -> ThermalAmber
            else -> CrimsonAlert
        }
    }
}

/** Small round Climate button on the home screen showing the car's interior temperature. */
@Composable
private fun ClimateTempNavButton(
    temperatureText: String,
    temperatureColor: Color,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    key(isActive, enabled) {
        Box(
            modifier = modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color(0xFF181818))
                .border(if (isActive) 2.dp else 1.dp, if (isActive) activeColor else StealthBorder, CircleShape)
                .alpha(if (enabled) 1f else 0.35f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .spokenLabel(stringResource(R.string.ready_climate))
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = temperatureText,
                color = temperatureColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Small circular button that opens the vehicle selector on accounts with several vehicles. */
@Composable
private fun SwapVehicleButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .border(1.dp, StealthBorder, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .spokenLabel(stringResource(R.string.ready_swap))
            .testTag("swap_vehicle_button"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.SwapHoriz,
            contentDescription = null,
            tint = LucidSilver,
            modifier = Modifier.size(14.dp)
        )
    }
}

/**
 * Lists the account's vehicles so the user can pick which one to control. Shown once when an
 * account has several vehicles and none is chosen, and again from the dashboard's swap button.
 */
@Composable
private fun VehicleSelectorView(
    uiState: GravityWatchUiState,
    onSelectVehicle: (String) -> Unit,
    onCancel: () -> Unit
) {
    val hasCurrentChoice = uiState.vehicles.any { it.vehicleId == uiState.selectedVehicleId }
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .rotaryScroll(scrollState)
            .verticalScroll(scrollState)
            .padding(horizontal = 22.dp, vertical = 26.dp)
            .testTag("vehicle_selector"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.ui_choose_vehicle),
            color = EurekaGold,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        uiState.vehicles.forEach { vehicle ->
            val isCurrent = vehicle.vehicleId == uiState.selectedVehicleId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(StealthCard)
                    .border(
                        width = if (isCurrent) 1.5.dp else 1.dp,
                        color = if (isCurrent) EurekaGold else StealthBorder,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelectVehicle(vehicle.vehicleId) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("vehicle_option_${vehicle.vehicleId}"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = vehicle.nickname,
                    color = LucidPlatinum,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${vehicle.model.displayName} · VIN …${vehicle.vin.takeLast(6)}",
                    color = LucidSilver,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = vehicleLastSeenText(vehicle),
                    color = LucidSilver,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
        }
        if (hasCurrentChoice) {
            Spacer(modifier = Modifier.height(6.dp))
            SmallChipButton(stringResource(R.string.ui_cancel), false, onCancel, "vehicle_selector_cancel")
        }
    }
}

/** Battery level plus how long ago the car last reported, e.g. "66% · 2m ago". */
@Composable
private fun vehicleLastSeenText(
    vehicle: GravityVehicleSnapshot,
    nowMs: Long = System.currentTimeMillis()
): String {
    val battery = if (vehicle.hasBatteryReading) "${vehicle.batteryPercent.roundToInt()}%" else "--"
    if (vehicle.lastUpdatedMs <= 0L) return battery
    val ageMinutes = ((nowMs - vehicle.lastUpdatedMs) / 60_000L).coerceAtLeast(0L)
    val age = when {
        ageMinutes < 2 -> stringResource(R.string.ready_now)
        ageMinutes < 60 -> stringResource(R.string.ready_minutes, ageMinutes)
        ageMinutes < 48 * 60 -> stringResource(R.string.ready_hours, ageMinutes / 60)
        else -> stringResource(R.string.ready_days, ageMinutes / (24 * 60))
    }
    return "$battery · $age"
}

@Composable
internal fun ControlIconButton(
    @DrawableRes drawableRes: Int,
    contentDesc: String,
    isActive: Boolean,
    isPrimaryCenter: Boolean,
    activeColor: Color,
    inactiveColor: Color = StealthBorder,
    iconTint: Color = Color(0xFFDEC79B),
    size: Dp? = null,
    onClick: () -> Unit,
    enabled: Boolean = true,
    unknown: Boolean = false,
    testTag: String
) {
    val buttonSize = size ?: if (isPrimaryCenter) 62.4.dp else 55.2.dp
    val borderColor = if (unknown) StealthBorder else if (isActive) activeColor else inactiveColor

    // Keyed on the ring and frozen state: on the watch the ring sometimes kept its previous
    // colour after the closure state changed (yellow on a closed trunk). Rebuilding the button
    // whenever either changes guarantees a fresh draw.
    key(isActive, enabled) {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .clip(CircleShape)
                .then(
                    if (borderColor != Color.Transparent) {
                        Modifier.border(
                            width = if (isPrimaryCenter || isActive) 2.dp else 1.dp,
                            color = borderColor,
                            shape = CircleShape
                        )
                    } else {
                        Modifier
                    }
                )
                .alpha(if (enabled) 1f else 0.35f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = contentDesc }
                .testTag(testTag)
                .background(ObsidianBlack),
            propagateMinConstraints = true
        ) {
            if (unknown) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("?", color = Color.White, fontSize = 22.sp)
                }
            } else if (isPrimaryCenter) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(buttonSize * (100f / 116f))
                            .clip(CircleShape)
                            .background(Color(0xFF1B1B1B)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = drawableRes),
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            } else {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/**
 * Its children side by side when they fit, else one above the other. A row squeezed the last
 * one: "Aktualisieren" and "Abmelden" do not fit a small watch, and the second wrapped mid-word.
 */
@Composable
private fun SideBySideOrStacked(gap: Dp, content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gaps = gapPx * (placeables.size - 1).coerceAtLeast(0)
        val rowWidth = placeables.sumOf { it.width } + gaps
        if (rowWidth <= constraints.maxWidth) {
            val height = placeables.maxOfOrNull { it.height } ?: 0
            layout(rowWidth, height) {
                var x = 0
                placeables.forEach {
                    it.placeRelative(x, (height - it.height) / 2)
                    x += it.width + gapPx
                }
            }
        } else {
            val width = placeables.maxOfOrNull { it.width } ?: 0
            layout(width, placeables.sumOf { it.height } + gaps) {
                var y = 0
                placeables.forEach {
                    it.placeRelative((width - it.width) / 2, y)
                    y += it.height + gapPx
                }
            }
        }
    }
}

@Composable
internal fun SmallChipButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    activeColor: Color = EurekaGold
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) activeColor else StealthCard)
            .border(
                width = 1.dp,
                color = if (active) activeColor else StealthBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) ObsidianBlack else LucidPlatinum,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Frunk / trunk artwork is model-specific. The Air variants are placeholders (generated from
 * Icon Images/air_frunk_trunk.jpg) until final Air icons are supplied. UNKNOWN falls back to Gravity.
 */
@DrawableRes
private fun frunkIconRes(model: VehicleModel, isOpen: Boolean): Int = when (model) {
    VehicleModel.AIR -> if (isOpen) R.drawable.btn_frunk_open_air else R.drawable.btn_open_frunk_air
    else -> if (isOpen) R.drawable.btn_frunk_open else R.drawable.btn_open_frunk
}

@DrawableRes
private fun trunkIconRes(model: VehicleModel, isOpen: Boolean): Int = when (model) {
    VehicleModel.AIR -> if (isOpen) R.drawable.btn_trunk_open_air else R.drawable.btn_open_trunk_air
    else -> if (isOpen) R.drawable.btn_trunk_open else R.drawable.btn_open_trunk
}

/** A gold spinner with no track behind it. */
@Composable
private fun progressColors() = ProgressIndicatorDefaults.colors(
    indicatorColor = EurekaGold,
    trackColor = Color.Transparent
)
