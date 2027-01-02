package com.droid.lucidgravitywatch.ui

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

/** How many parts of the screen ask for it to stay on, by the view they are drawn in. Main thread only. */
private val screenOnRequests = WeakHashMap<View, Int>()

/**
 * Keeps the watch's screen on for as long as this is part of what is shown. More than one part
 * may ask at a time (a command that waits for the car, the diagnostic log's page): the screen
 * goes back to its own timeout when the last of them is gone.
 */
@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        screenOnRequests[view] = (screenOnRequests[view] ?: 0) + 1
        view.keepScreenOn = true
        onDispose {
            val left = (screenOnRequests[view] ?: 1) - 1
            if (left > 0) {
                screenOnRequests[view] = left
            } else {
                screenOnRequests.remove(view)
                view.keepScreenOn = false
            }
        }
    }
}
