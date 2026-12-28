package com.droid.lucidgravitywatch.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droid.lucidgravitywatch.BuildConfig
import com.droid.lucidgravitywatch.theme.CrimsonAlert
import com.droid.lucidgravitywatch.theme.LucidSilver
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import kotlinx.coroutines.launch

/**
 * Settings, opened by tapping the battery level on the home screen: units, the screen lock
 * requirement for opening commands, waking the car on open, and sign-out. Always reachable while signed in, including
 * when the car is asleep or the controls are frozen.
 */
@Composable
internal fun SettingsPage(
    uiState: GravityWatchUiState,
    onToggleTemperatureUnit: () -> Unit,
    onToggleScreenLockRequired: () -> Unit,
    onToggleWakeOnOpen: () -> Unit,
    onLogout: () -> Unit
) {
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        ScrollablePage(title = "SETTINGS", uiState = uiState, testTag = "settings_page") {
            ValueRow(
                label = "Temperature",
                value = if (uiState.useFahrenheit) "°F" else "°C",
                enabled = true,
                onClick = onToggleTemperatureUnit,
                testTag = "settings_temperature_unit"
            )
            ToggleRow(
                label = "Watch lock needed",
                isOn = uiState.requireScreenLock,
                enabled = true,
                onClick = onToggleScreenLockRequired,
                testTag = "settings_screen_lock",
                detail = "to unlock or open the car"
            )
            ToggleRow(
                label = "Wake car on open",
                isOn = uiState.wakeOnOpen,
                enabled = true,
                onClick = onToggleWakeOnOpen,
                testTag = "settings_wake_on_open",
                detail = "off: tap Car asleep to wake"
            )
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
                label = "Sign Out",
                isOn = false,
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
        }
        if (confirmSignOut) {
            ConfirmationOverlay(
                prompt = "Sign Out?",
                onCancel = { confirmSignOut = false },
                onConfirm = {
                    confirmSignOut = false
                    onLogout()
                }
            )
        }
    }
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
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
                scope.launch { scrollState.scrollBy(event.verticalScrollPixels) }
                true
            }
            .focusRequester(focusRequester)
            .focusable()
            .verticalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 26.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        PageTitle(title)
        PageStatusLine(uiState)
        content()
    }
}
