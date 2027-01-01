package com.droid.lucidgravitywatch

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.droid.lucidgravitywatch.complication.BatteryComplicationService
import com.droid.lucidgravitywatch.network.OkHttpLucidGrpcTransport
import com.droid.lucidgravitywatch.repository.DiagnosticLogSwitch
import com.droid.lucidgravitywatch.repository.LucidCloudVehicleRepository
import com.droid.lucidgravitywatch.repository.LucidVehicleRepository
import com.droid.lucidgravitywatch.storage.KeystoreLockCanary
import com.droid.lucidgravitywatch.storage.LockCanary
import com.droid.lucidgravitywatch.storage.NoLockCanary
import com.droid.lucidgravitywatch.storage.ScreenLockCheck
import com.droid.lucidgravitywatch.storage.SessionStore
import com.droid.lucidgravitywatch.storage.SharedPreferencesSessionStore
import com.droid.lucidgravitywatch.summary.SharedPreferencesVehicleSummaryStore
import com.droid.lucidgravitywatch.summary.VehicleSummaryTracker
import com.droid.lucidgravitywatch.tile.VehicleTileService
import com.droid.lucidgravitywatch.util.AndroidWifiAddressSource
import com.droid.lucidgravitywatch.util.AppLog
import com.droid.lucidgravitywatch.util.DiagnosticLog
import com.droid.lucidgravitywatch.util.LogShare
import com.droid.lucidgravitywatch.util.WearPhoneLinkOpener

/**
 * The objects the activity, the tile and the complication share: one session store (and with it
 * one token refresh at a time), one HTTP client and one summary of the car, however many of the
 * three are alive in the process.
 */
class LucidServices(
    val sessionStore: SessionStore,
    val repository: LucidVehicleRepository,
    val summaryTracker: VehicleSummaryTracker,
    /**
     * Tells whether the screen lock was taken off since the last sign-in with the password.
     * The app's screen, the tile and the complication share the one there is.
     */
    val lockCanary: LockCanary = NoLockCanary,
    /**
     * Notes a missing screen lock whenever the tile or the complication is drawn, so that it is
     * not missed while the app's screen is closed (see [ScreenLockCheck]).
     */
    val screenLockCheck: ScreenLockCheck = ScreenLockCheck(sessionStore, isDeviceSecure = { true }, lockCanary),
    /** Hands the diagnostic log over from the Details page; null where there is nothing to hand over. */
    val logShare: LogShare? = null
) {
    companion object {
        @Volatile
        private var instance: LucidServices? = null

        fun get(context: Context): LucidServices =
            instance ?: synchronized(this) {
                instance ?: create(context.applicationContext).also { instance = it }
            }

        /** Replaces the shared objects, for tests. Pass null to go back to the real ones. */
        fun setForTest(services: LucidServices?) {
            instance = services
        }

        private fun create(appContext: Context): LucidServices {
            val sessionStore = SharedPreferencesSessionStore(appContext)
            val summaryTracker = VehicleSummaryTracker(
                store = SharedPreferencesVehicleSummaryStore(appContext),
                initiallyPrivate = sessionStore.privateSurfaces(),
                requestSurfaceUpdate = { requestSurfaceUpdate(appContext) }
            )
            // The app's own folder on the watch's shared storage, which a computer reaches over
            // adb; the private folder when the watch has none.
            val diagnosticLog = DiagnosticLog(
                directory = { appContext.getExternalFilesDir(null) ?: appContext.filesDir }
            )
            // The app and the watch, so that a log says what wrote it. Nothing of the account.
            val logHeader = "Lucid Access ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
            if (sessionStore.isDiagnosticLogEnabled()) diagnosticLog.start(logHeader)
            val logShare = LogShare(
                readLog = diagnosticLog::read,
                wifi = AndroidWifiAddressSource(appContext),
                phone = WearPhoneLinkOpener(appContext)
            )
            val repository = LucidCloudVehicleRepository(
                transport = OkHttpLucidGrpcTransport(),
                sessionStore = sessionStore,
                autoWakeSleepingVehicle = true,
                vehicleStateObserver = summaryTracker,
                diagnosticLog = object : DiagnosticLogSwitch {
                    override fun set(on: Boolean) {
                        if (on) {
                            diagnosticLog.start(logHeader)
                        } else {
                            // The two rows that hand the log over go with the switch.
                            logShare.close()
                            diagnosticLog.stop()
                        }
                    }

                    override fun erase() {
                        // Signed out: nothing of the log is left to read, on the watch or off it.
                        logShare.close()
                        diagnosticLog.clear()
                    }
                }
            )
            val lockCanary = KeystoreLockCanary(appContext)
            val screenLockCheck =
                ScreenLockCheck(sessionStore, isDeviceSecure = { isDeviceSecure(appContext) }, lockCanary)
            return LucidServices(sessionStore, repository, summaryTracker, lockCanary, screenLockCheck, logShare)
        }

        /** Whether the watch has a screen lock (PIN or pattern) now. */
        fun isDeviceSecure(context: Context): Boolean =
            (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true

        /** Asks the system to redraw the tile and the complication, wherever they are in use. */
        private fun requestSurfaceUpdate(appContext: Context) {
            runCatching {
                TileService.getUpdater(appContext).requestUpdate(VehicleTileService::class.java)
            }.onFailure { AppLog.w("LucidServices") { "Tile update request failed: ${it.javaClass.simpleName}" } }
            runCatching {
                ComplicationDataSourceUpdateRequester
                    .create(appContext, ComponentName(appContext, BatteryComplicationService::class.java))
                    .requestUpdateAll()
            }.onFailure { AppLog.w("LucidServices") { "Complication update request failed: ${it.javaClass.simpleName}" } }
        }
    }
}
