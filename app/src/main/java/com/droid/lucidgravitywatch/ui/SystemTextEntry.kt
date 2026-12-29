package com.droid.lucidgravitywatch.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import com.droid.lucidgravitywatch.util.AppLog

/**
 * The text entry screen among [candidates] (best match first) that is part of the watch's own
 * system software, or null when none is. The account e-mail and the password are typed there, so
 * an app the user installed must never be the one that gets them, whatever it has registered for.
 */
internal fun systemTextEntryScreen(candidates: List<ResolveInfo>): ComponentName? =
    candidates.firstNotNullOfOrNull { candidate ->
        val activity = candidate.activityInfo ?: return@firstNotNullOfOrNull null
        val isSystem = ((activity.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
        if (isSystem && activity.exported) ComponentName(activity.packageName, activity.name) else null
    }

/**
 * Addresses this text entry request to the watch's own text entry screen. Left as it was, the
 * request goes to whatever app answers to its action, and the system may offer or pick an
 * installed app for it.
 *
 * Where the watch has no such screen that can be found, the request stays as it was: text could
 * not be entered at all otherwise.
 */
internal fun Intent.onlyForSystemTextEntry(context: Context): Intent {
    val candidates = runCatching {
        @Suppress("DEPRECATION") // the replacement needs Android 13
        context.packageManager.queryIntentActivities(this, PackageManager.MATCH_SYSTEM_ONLY)
    }.getOrDefault(emptyList())
    val screen = systemTextEntryScreen(candidates)
    if (screen != null) {
        component = screen
    } else {
        AppLog.w("TextEntry") { "No system text entry screen found" }
    }
    return this
}
