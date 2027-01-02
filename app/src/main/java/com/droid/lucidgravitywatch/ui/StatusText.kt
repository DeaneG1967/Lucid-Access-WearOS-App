package com.droid.lucidgravitywatch.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import com.droid.lucidgravitywatch.R

/** Render stable ViewModel labels in the current configuration, preserving custom cloud errors. */
@Composable
internal fun statusText(message: String): String {
    if (message.endsWith(" not confirmed by car")) {
        return stringResource(R.string.not_confirmed, statusText(message.removeSuffix(" not confirmed by car")))
    }
    if (" failed: " in message) {
        return stringResource(R.string.failed_action, statusText(message.substringBefore(" failed: ")),
            statusText(message.substringAfter(" failed: ")))
    }
    val action = message.removeSuffix("…")
    val suffix = if (action == message) "" else "…"
    if (action.startsWith("Charge Limit ")) return stringResource(R.string.ready_level, action.removePrefix("Charge Limit ")) + suffix
    if (action.startsWith("Charge Rate ")) return stringResource(R.string.ready_rate, action.removePrefix("Charge Rate ")) + suffix
    if (action.startsWith("Open: ")) {
        // Door positions (FL FR RL RR) are shown as they are; the frunk and the trunk have names.
        val open = action.removePrefix("Open: ").split(", ").map {
            when (it) {
                "Frunk" -> stringResource(R.string.closure_frunk)
                "Trunk" -> stringResource(R.string.closure_trunk)
                else -> it
            }
        }
        return stringResource(R.string.ready_doors, open.joinToString(", "))
    }
    val key = when (action) {
        "Car asleep" -> R.string.status_car_asleep
        "Status unknown" -> R.string.status_car_status_unknown
        "Reading car status" -> R.string.status_reading_car_status
        "Tap screen to wake app" -> R.string.status_tap_screen_to_use_app
        "Waking car" -> R.string.status_waking_car
        "Sending command" -> R.string.status_sending_command
        "Car updating" -> R.string.status_car_updating
        "Car is in gear" -> R.string.status_car_moving
        "Keep Climate is on" -> R.string.status_keep_climate_on
        "No recent report" -> R.string.status_no_recent_report
        "Rate limited, retrying" -> R.string.status_rate_limited_retrying
        "Lucid cloud unavailable" -> R.string.status_lucid_cloud_unavailable
        "Cloud timed out" -> R.string.status_cloud_timed_out
        "Not permitted" -> R.string.status_not_permitted
        "Vehicle not found" -> R.string.status_vehicle_not_found
        "Bad reply from cloud" -> R.string.status_bad_reply_from_cloud
        "No internet" -> R.string.status_no_internet
        "Network timed out" -> R.string.status_network_timed_out
        "Network error" -> R.string.status_network_error
        "Not sent in time" -> R.string.status_not_sent_in_time
        "Wrong email or password" -> R.string.status_wrong_email_or_password
        "Watch screen lock needed" -> R.string.status_watch_screen_lock_needed
        "Set a watch screen lock to sign in" -> R.string.status_sign_in_needs_screen_lock
        "Watch lock is new. Sign in again." -> R.string.status_watch_lock_not_trusted
        "Sign in again to turn this off" -> R.string.status_sign_in_to_turn_lock_off
        "Sign-in expired. Sign in again." -> R.string.status_sign_in_expired_sign_in_again
        "Enter your Lucid account email" -> R.string.status_enter_your_lucid_account_email
        "Enter your Lucid account password" -> R.string.status_enter_your_lucid_account_password
        "Locking doors" -> R.string.status_locking_doors
        "Unlocking doors" -> R.string.status_unlocking_doors
        "Opening Frunk" -> R.string.status_opening_frunk
        "Closing Frunk" -> R.string.status_closing_frunk
        "Opening Rear Trunk" -> R.string.status_opening_rear_trunk
        "Closing Rear Trunk" -> R.string.status_closing_rear_trunk
        "Opening Charge Port" -> R.string.status_opening_charge_port
        "Closing Charge Port" -> R.string.status_closing_charge_port
        "Cracking Windows" -> R.string.status_cracking_windows
        "Closing Windows" -> R.string.status_closing_windows
        "Starting Charge" -> R.string.status_starting_charge
        "Stopping Charge" -> R.string.status_stopping_charge
        "Flashing lights" -> R.string.status_flashing_lights
        "Honking horn" -> R.string.status_honking_horn
        "All closed" -> R.string.status_all_closed
        "Starting Climate" -> R.string.ready_start
        "Stopping Climate" -> R.string.ready_stop
        "Setting Cabin Temp" -> R.string.ready_temp
        "Enabling Max AC" -> R.string.ready_max
        "Disabling Max AC" -> R.string.ready_nomax
        "Enabling Max Defrost" -> R.string.ready_defrost
        "Disabling Defrost" -> R.string.ready_nodefrost
        "Setting Seats & Wheel" -> R.string.ready_both
        "Setting Seats" -> R.string.ready_seats
        "Steering Heat On" -> R.string.ready_wheel
        "Steering Heat Off" -> R.string.ready_nowheel
        "Starting Battery Precon" -> R.string.ready_pre
        "Stopping Battery Precon" -> R.string.ready_nopre
        "Wake" -> R.string.ready_wake
        "Sign-in expired" -> R.string.ready_expired
        "Could not restore sign-in" -> R.string.ready_restore
        "Not supported by cloud" -> R.string.ready_unsupported
        "Enter your Lucid account email and password." -> R.string.ready_enter
        "Unplugged" -> R.string.ready_unplug
        "Discharging (V2X)" -> R.string.ready_v2x
        "Plugged In" -> R.string.ready_connected
        "Connecting" -> R.string.ready_connect
        "Authorizing PnC" -> R.string.ready_pnc
        "Authorizing" -> R.string.ready_auth
        "Authorized" -> R.string.ready_ok
        "Preparing" -> R.string.ready_prep
        "Complete" -> R.string.ready_complete
        "Charge Error" -> R.string.ready_error
        "Charger Fault" -> R.string.ready_fault
        "Not Authorized" -> R.string.ready_denied
        "Stopped" -> R.string.ready_stopped
        "Paused" -> R.string.ready_paused
        "Charge Fault" -> R.string.ready_bad
        "Ready to Discharge" -> R.string.ready_ready
        "Preparing Discharge" -> R.string.ready_prepd
        "Discharging" -> R.string.ready_dis
        "Discharge Complete" -> R.string.ready_done
        "Discharge Stopped" -> R.string.ready_halt
        "Discharge Fault" -> R.string.ready_dfault
        "Discharge Unavailable" -> R.string.ready_na
        "Low Voltage" -> R.string.ready_low
        "Cable Lock Fault" -> R.string.ready_cablelock
        "Cable Fault" -> R.string.ready_cable
        "Temperature Limit" -> R.string.ready_limit
        "Scheduled" -> R.string.ready_scheduled
        "Charging" -> R.string.ready_charging
        "Flashing headlights" -> R.string.status_flashing_lights
        else -> return message
    }
    val text = stringResource(key)
    return if (message.endsWith("…") && !text.endsWith("…")) "$text…" else text
}

internal fun Modifier.spokenLabel(label: String) = semantics { contentDescription = label }

@Composable
internal fun Modifier.spokenState(label: String, enabled: Boolean): Modifier {
    val state = stringResource(if (enabled) R.string.ready_on else R.string.ready_off)
    return spokenLabel("$label $state")
}
