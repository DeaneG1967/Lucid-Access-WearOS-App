package com.droid.lucidgravitywatch.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.input.RemoteInputIntentHelper
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.theme.LucidGravityWatchTheme
import com.droid.lucidgravitywatch.viewmodel.GravityWatchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The e-mail address and the password are typed in the watch's own text entry screen only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class SystemTextEntryTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun textEntryScreen(
        packageName: String,
        system: Boolean,
        exported: Boolean = true
    ) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            this.packageName = packageName
            name = "$packageName.TextEntryActivity"
            this.exported = exported
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
            }
        }
    }

    private val installedApp = textEntryScreen("com.example.keylogger", system = false)
    private val systemApp = textEntryScreen("com.google.android.wearable.app", system = true)

    @Test
    fun onlyAScreenOfTheWatchSystem_isChosenForTextEntry() {
        assertEquals(
            ComponentName("com.google.android.wearable.app", "com.google.android.wearable.app.TextEntryActivity"),
            systemTextEntryScreen(listOf(installedApp, systemApp))
        )
        // An installed app is never chosen, even when it is the only one that answers.
        assertNull(systemTextEntryScreen(listOf(installedApp)))
        assertNull(systemTextEntryScreen(emptyList()))
        // A screen that other apps may not open, or one with nothing known about it, is no use.
        assertNull(systemTextEntryScreen(listOf(textEntryScreen("android", system = true, exported = false))))
        assertNull(systemTextEntryScreen(listOf(ResolveInfo())))
    }

    @Test
    fun theFirstSystemScreen_isTheOneChosen() {
        val second = textEntryScreen("com.samsung.android.wearable.input", system = true)

        assertEquals(
            "com.google.android.wearable.app",
            systemTextEntryScreen(listOf(installedApp, systemApp, second))?.packageName
        )
    }

    private fun tapPasswordField(): Intent {
        composeTestRule.setContent {
            LucidGravityWatchTheme {
                GravityWatchScreen(
                    uiState = GravityWatchUiState(isAuthenticated = false, selectedRegion = LucidRegion.US),
                    onSelectRegion = {},
                    onLogin = { _, _, _ -> }
                )
            }
        }
        // The e-mail step first; the password field takes its place.
        composeTestRule.onNodeWithTag("login_email_input").performClick()
        val activity = shadowOf(composeTestRule.activity)
        val emailRequest = activity.nextStartedActivityForResult
        val results = Intent()
        android.app.RemoteInput.addResultsToIntent(
            arrayOf(android.app.RemoteInput.Builder(LOGIN_EMAIL_INPUT_KEY).build()),
            results,
            android.os.Bundle().apply { putCharSequence(LOGIN_EMAIL_INPUT_KEY, "owner@example.com") }
        )
        activity.receiveResult(emailRequest.intent, android.app.Activity.RESULT_OK, results)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("login_password_input").performClick()
        return activity.nextStartedActivityForResult.intent
    }

    @Test
    fun passwordEntry_isAddressedToTheSystemScreen_whenAnInstalledAppAnswersToo() {
        val request = RemoteInputIntentHelper.createActionRemoteInputIntent()
        @Suppress("DEPRECATION")
        shadowOf(composeTestRule.activity.packageManager)
            .addResolveInfoForIntent(request, listOf(installedApp, systemApp))

        val sent = tapPasswordField()

        assertEquals(request.action, sent.action)
        assertEquals(
            ComponentName("com.google.android.wearable.app", "com.google.android.wearable.app.TextEntryActivity"),
            sent.component
        )
    }

    @Test
    fun passwordEntry_isNeverAddressedToAnInstalledApp() {
        val request = RemoteInputIntentHelper.createActionRemoteInputIntent()
        @Suppress("DEPRECATION")
        shadowOf(composeTestRule.activity.packageManager)
            .addResolveInfoForIntent(request, listOf(installedApp))

        // No system screen found: the request stays open, as before, so text can be entered.
        assertNull(tapPasswordField().component)
    }

    @Test
    fun theManifest_letsTheAppSeeTextEntryScreens() {
        // Without this the search for the system's screen finds nothing on Android 11 and later.
        val action = RemoteInputIntentHelper.createActionRemoteInputIntent().action
        val manifest = File("src/main/AndroidManifest.xml").readText()

        assertEquals("android.support.wearable.input.action.REMOTE_INPUT", action)
        assertTrue(manifest.substringAfter("<queries>").substringBefore("</queries>").contains("\"$action\""))
    }
}
