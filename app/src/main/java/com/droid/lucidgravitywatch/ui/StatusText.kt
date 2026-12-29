package com.droid.lucidgravitywatch.ui

import androidx.compose.runtime.Composable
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
    val key = when (message.removeSuffix("…")) {
        "Car asleep" -> R.string.status_car_asleep
        "Reading car status" -> R.string.status_reading_car_status
        "Waking car" -> R.string.status_waking_car
        "Sending command" -> R.string.status_sending_command
        "Car updating" -> R.string.status_car_updating
        "Rate limited, retrying" -> R.string.status_rate_limited_retrying
        "Lucid cloud unavailable" -> R.string.status_lucid_cloud_unavailable
        "Cloud timed out" -> R.string.status_cloud_timed_out
        "Not permitted" -> R.string.status_not_permitted
        "Vehicle not found" -> R.string.status_vehicle_not_found
        "Bad reply from cloud" -> R.string.status_bad_reply_from_cloud
        "No internet" -> R.string.status_no_internet
        "Network timed out" -> R.string.status_network_timed_out
        "Network error" -> R.string.status_network_error
        "Wrong email or password" -> R.string.status_wrong_email_or_password
        "Watch screen lock needed" -> R.string.status_watch_screen_lock_needed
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
        else -> return message
    }
    val text = stringResource(key)
    return if (message.endsWith("…") && !text.endsWith("…")) "$text…" else text
}
