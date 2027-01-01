package com.droid.lucidgravitywatch

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.lifecycle.Lifecycle
import com.droid.lucidgravitywatch.theme.LucidGravityWatchTheme
import com.droid.lucidgravitywatch.ui.GravityWatchApp
import com.droid.lucidgravitywatch.viewmodel.GravityWatchViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: GravityWatchViewModel by viewModels {
        // Shared with the tile and the complication (see LucidServices).
        // The view model outlives this activity when the configuration changes (language, font
        // size): what it is given must not hold on to the activity.
        val appContext = applicationContext
        GravityWatchViewModel.Factory(
            repository = LucidServices.get(appContext).repository,
            isDeviceSecure = {
                (appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
            },
            wallClockMs = { System.currentTimeMillis() },
            lockCanary = LucidServices.get(appContext).lockCanary
        )
    }

    private val powerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> syncInteractivePowerState(forceInteractive = true)
                Intent.ACTION_SCREEN_OFF -> viewModel.setInteractivePowerState(false)
                else -> syncInteractivePowerState()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A tap that lands here through another app's window drawn on top is dropped: such a
        // window could show anything over "Unlock Doors?" and its confirm button.
        window.decorView.filterTouchesWhenObscured = true
        setContent {
            LucidGravityWatchTheme {
                // The app's background and the default colour for text and icons.
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        propagateMinConstraints = true
                    ) {
                        GravityWatchApp(
                            viewModel = viewModel,
                            logShare = LucidServices.get(applicationContext).logShare
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(powerStateReceiver, filter)
        syncInteractivePowerState()
    }

    override fun onResume() {
        super.onResume()
        // The lifecycle still says STARTED inside onResume, so say it here: without this a resume
        // with no change of window focus would leave the app in its slow, paused mode.
        syncInteractivePowerState(isActivityResumed = true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android may tell of the lost focus after onStop. Taken up then, it would read as "still
        // on screen, dimmed" and start the slow polling again in an app nobody can see, for as
        // long as the process lives. A stopped activity has nothing to say until it is started.
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        syncInteractivePowerState()
    }

    override fun onPause() {
        // Still visible but not interactive (e.g. display dimming): poll slowly until stopped
        viewModel.setInteractivePowerState(false)
        super.onPause()
    }

    override fun onStop() {
        // Not visible any more (backgrounded, or the watch returned to its face): stop polling so a
        // hidden app never spends the watch's battery or Lucid's rate limit.
        viewModel.suspendPolling()
        unregisterReceiver(powerStateReceiver)
        super.onStop()
    }

    private fun syncInteractivePowerState(
        forceInteractive: Boolean? = null,
        isActivityResumed: Boolean = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    ) {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isScreenInteractive = forceInteractive ?: (powerManager?.isInteractive ?: true)
        viewModel.setInteractivePowerState(isActivityResumed && isScreenInteractive)
    }
}

