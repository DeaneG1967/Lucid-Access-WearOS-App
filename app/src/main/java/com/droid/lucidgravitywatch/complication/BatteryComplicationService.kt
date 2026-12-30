package com.droid.lucidgravitywatch.complication

import android.app.PendingIntent
import android.content.Context
import androidx.wear.watchface.complications.data.TimeRange
import java.time.Instant
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.droid.lucidgravitywatch.LucidServices
import com.droid.lucidgravitywatch.MainActivity
import com.droid.lucidgravitywatch.R
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.summary.VehicleSummary

/**
 * A watch face complication with the car's battery level, as a gauge (RANGED_VALUE) or as text
 * (SHORT_TEXT). The system asks for it every 30 minutes; a summary older than ten minutes is
 * refreshed from Lucid first, which never wakes the car. Tapping it opens the app.
 */
class BatteryComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        BatteryComplication.dataFor(PREVIEW_SUMMARY, type, icon = icon(), tapAction = null, context = this)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val summary = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val services = LucidServices.get(applicationContext)
            services.screenLockCheck.noteMissingLock()
            services.summaryTracker.currentOrRefreshed(services.repository)
        }
        val now = System.currentTimeMillis()
        val fresh = summary?.takeIf { BatteryComplication.isCurrent(it, now) }
        return BatteryComplication.dataFor(fresh, request.complicationType, icon(), openAppIntent(this), this)
    }

    private fun icon(): MonochromaticImage =
        MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_complication_battery)).build()

    companion object {
        private val PREVIEW_SUMMARY = VehicleSummary(
            vehicleId = "preview",
            nickname = "Lucid",
            batteryPercent = 78,
            rangeKm = 540.0,
            lockState = LockState.LOCKED,
            isCharging = false,
            isPluggedIn = false,
            updatedAtMs = 0L
        )

        fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

/** Builds the complication's data, apart from the service so it can be tested. */
object BatteryComplication {
    // Two scheduled updates. A recent cloud check alone cannot renew an old reading.
    private const val MAX_AGE_MS = 60L * 60_000L

    internal fun isCurrent(summary: VehicleSummary, now: Long): Boolean =
        summary.reportedAtMs > 0 && now - summary.reportedAtMs in 0 until MAX_AGE_MS

    private fun validity(summary: VehicleSummary?): TimeRange {
        val stamp = summary?.reportedAtMs ?: 0L
        if (stamp <= 0) return TimeRange.ALWAYS // preview or no-data placeholder
        return TimeRange.between(Instant.ofEpochMilli(stamp), Instant.ofEpochMilli(stamp + MAX_AGE_MS))
    }


    /** What a screen reader says; also the only place the lock state appears. */
    fun description(summary: VehicleSummary?, context: android.content.Context? = null): String {
        if (summary == null) return context?.getString(R.string.ready_nodata) ?: "Car battery unknown. Open Lucid Access."
        val lock = when (summary.lockState) {
            LockState.LOCKED -> ", " + (context?.getString(R.string.ready_locked) ?: "locked") +
                // Locked with a door, the frunk or the trunk open is not a shut car.
                if (summary.hasOpenClosure) ", " + (context?.getString(R.string.ready_car_open) ?: "car open") else ""
            LockState.UNLOCKED -> ", " + (context?.getString(R.string.ready_unlocked) ?: "unlocked")
            else -> ""
        }
        val charging = if (summary.isCharging) ", " + (context?.getString(R.string.ready_charging) ?: "charging") else ""
        return (context?.getString(R.string.ready_battery, summary.batteryPercent.toString())
            ?: "Car battery ${summary.batteryPercent} percent") + charging + lock
    }

    fun dataFor(
        summary: VehicleSummary?,
        type: ComplicationType,
        icon: MonochromaticImage?,
        tapAction: PendingIntent?,
        context: android.content.Context? = null
    ): ComplicationData? {
        val description = PlainComplicationText.Builder(description(summary, context)).build()
        return when (type) {
            ComplicationType.RANGED_VALUE -> {
                if (summary == null) return noData(type, description, icon, tapAction)
                RangedValueComplicationData.Builder(
                    value = summary.batteryPercent.toFloat(),
                    min = 0f,
                    max = 100f,
                    contentDescription = description
                )
                    .setValidTimeRange(validity(summary))
                    .setText(PlainComplicationText.Builder("${summary.batteryPercent}%").build())
                    .setMonochromaticImage(icon)
                    .setTapAction(tapAction)
                    .build()
            }
            ComplicationType.SHORT_TEXT -> shortText(summary, description, icon, tapAction)
            else -> null
        }
    }

    private fun shortText(
        summary: VehicleSummary?,
        description: PlainComplicationText,
        icon: MonochromaticImage?,
        tapAction: PendingIntent?
    ): ShortTextComplicationData =
        ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(summary?.let { "${it.batteryPercent}%" } ?: "--").build(),
            contentDescription = description
        )
            .setValidTimeRange(validity(summary))
            .setMonochromaticImage(icon)
            .setTapAction(tapAction)
            .build()

    /** "No data" that still opens the app when tapped, so the user can sign in. */
    private fun noData(
        type: ComplicationType,
        description: PlainComplicationText,
        icon: MonochromaticImage?,
        tapAction: PendingIntent?
    ): ComplicationData = when (type) {
        ComplicationType.RANGED_VALUE -> NoDataComplicationData(
            RangedValueComplicationData.Builder(
                value = RangedValueComplicationData.PLACEHOLDER,
                min = 0f,
                max = 100f,
                contentDescription = description
            )
                .setText(PlainComplicationText.Builder("--").build())
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
        )
        else -> NoDataComplicationData()
    }
}
