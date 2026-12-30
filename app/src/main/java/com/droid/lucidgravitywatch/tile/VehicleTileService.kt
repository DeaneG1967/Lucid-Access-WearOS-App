package com.droid.lucidgravitywatch.tile

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.droid.lucidgravitywatch.R
import com.droid.lucidgravitywatch.LucidServices
import com.droid.lucidgravitywatch.MainActivity
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.summary.VehicleSummary
import com.droid.lucidgravitywatch.util.UnitDefaults
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * A tile with the car's battery level, range and lock state. It draws from the summary the app
 * keeps on the watch and refreshes it from Lucid when it is older than ten minutes; that reads the
 * car's last report and never wakes the car. Tapping the tile opens the app.
 */
class VehicleTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val job = scope.async {
                val services = LucidServices.get(applicationContext)
                services.screenLockCheck.noteMissingLock()
                val summary = services.summaryTracker.currentOrRefreshed(services.repository)
                val content = if (services.repository.privateSurfaces()) {
                    VehicleTileContent("Lucid Access", "--", getString(R.string.hidden),
                        getString(R.string.open_app), null, false)
                } else VehicleTileContent.from(
                    summary = summary,
                    signedIn = services.repository.getActiveSession() != null,
                    useMiles = services.sessionStore.isMilesPreferred(),
                    context = this@VehicleTileService
                )
                completer.set(VehicleTileRenderer.tile(content, packageName, MainActivity::class.java.name))
            }
            completer.addCancellationListener({ job.cancel() }, { it.run() })
            job.invokeOnCompletion { error ->
                if (error is kotlinx.coroutines.CancellationException) completer.setCancelled()
                else if (error != null) completer.setException(error)
            }
            "VehicleTileService.onTileRequest"
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(VehicleTileRenderer.RESOURCES_VERSION).build())
            "VehicleTileService.onTileResourcesRequest"
        }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** What the tile says, worked out separately from how it is drawn so it can be tested. */
data class VehicleTileContent(
    val title: String,
    /** The large line: the battery level, or "--" when there is nothing to show. */
    val headline: String,
    val detail: String,
    val footnote: String,
    /** 0-100, or null to draw no battery ring. */
    val batteryPercent: Int?,
    val isCharging: Boolean
) {
    companion object {
        fun from(
            summary: VehicleSummary?,
            signedIn: Boolean,
            useMiles: Boolean,
            locale: Locale = Locale.getDefault(),
            nowMs: Long = System.currentTimeMillis(),
            timeZone: TimeZone = TimeZone.getDefault(),
            context: android.content.Context? = null
        ): VehicleTileContent {
            if (!signedIn) {
                return VehicleTileContent("Lucid Access", "--", (context?.getString(R.string.ready_out) ?: "Not signed in"), (context?.getString(R.string.ready_tap) ?: "Tap to open"), null, false)
            }
            if (summary == null) {
                return VehicleTileContent("Lucid Access", "--", (context?.getString(R.string.ready_none) ?: "No car data yet"), (context?.getString(R.string.ready_tap) ?: "Tap to open"), null, false)
            }
            val range = if (useMiles) {
                "${(summary.rangeKm * UnitDefaults.KM_TO_MILES).roundToInt()} mi"
            } else {
                "${summary.rangeKm.roundToInt()} km"
            }
            val lock = when {
                // Locked with a door, the frunk or the trunk open: "Locked" alone would read as
                // "shut", and there is room for one word here.
                summary.lockState == LockState.LOCKED && summary.hasOpenClosure ->
                    (context?.getString(R.string.ready_car_open) ?: "Car open")
                summary.lockState == LockState.LOCKED -> (context?.getString(R.string.ready_locked) ?: "Locked")
                summary.lockState == LockState.UNLOCKED -> (context?.getString(R.string.ready_unlocked) ?: "Unlocked")
                else -> null
            }
            val charge = when {
                summary.isCharging -> (context?.getString(R.string.ready_charging) ?: "Charging")
                summary.isPluggedIn -> (context?.getString(R.string.ready_plugged) ?: "Plugged in")
                else -> null
            }
            val reported = summary.reportedAtMs.takeIf { it > 0L }
            val timestamp = reported ?: summary.updatedAtMs
            val time = formatReadingTime(timestamp, nowMs, locale, timeZone)
            // With a date in it the line is too long for a small round screen: the date already
            // says that this is an old reading, so "as of" goes.
            val label = when {
                reported == null -> (context?.getString(R.string.ready_checked) ?: "Checked") + " "
                isSameDay(timestamp, nowMs, timeZone) -> (context?.getString(R.string.ready_asof) ?: "as of") + " "
                else -> ""
            }
            // Keep the lock state visible. On a narrow watch omit the time of day
            // for older readings when the full local date and time would not fit.
            val prefix = lock?.let { "$it · " }.orEmpty() + label
            val reading = if (prefix.length + time.length > 26 && !isSameDay(timestamp, nowMs, timeZone)) {
                DateFormat.getDateInstance(DateFormat.SHORT, locale)
                    .apply { this.timeZone = timeZone }.format(Date(timestamp))
            } else time
            return VehicleTileContent(
                title = summary.nickname.ifBlank { "Lucid" },
                headline = "${summary.batteryPercent}%",
                detail = listOfNotNull(range, charge).joinToString(" · "),
                footnote = prefix + reading,
                batteryPercent = summary.batteryPercent,
                isCharging = summary.isCharging
            )
        }
    }
}

/**
 * The time of a reading, with its date when it was not taken today: a sleeping car's last report
 * can be days old, and "6:10 PM" alone would read as today's.
 */
internal fun formatReadingTime(timestampMs: Long, nowMs: Long, locale: Locale, timeZone: TimeZone): String {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT, locale).apply { this.timeZone = timeZone }
        .format(Date(timestampMs))
    if (isSameDay(timestampMs, nowMs, timeZone)) return time
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale)
        .apply { this.timeZone = timeZone }
        .format(Date(timestampMs))
}

internal fun isSameDay(firstMs: Long, secondMs: Long, timeZone: TimeZone): Boolean {
    val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT).apply { this.timeZone = timeZone }
    return day.format(Date(firstMs)) == day.format(Date(secondMs))
}

/** Draws [VehicleTileContent] with the basic ProtoLayout elements. */
object VehicleTileRenderer {
    const val RESOURCES_VERSION = "1"
    /** How often the system asks for the tile again while it is in the carousel. */
    const val FRESHNESS_INTERVAL_MS = 30 * 60_000L

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SILVER = 0xFFB8BCC4.toInt()
    private const val GOLD = 0xFFD4AF37.toInt()
    private const val GREEN = 0xFF32D74B.toInt()
    private const val YELLOW = 0xFFFFEA00.toInt()
    private const val TRACK = 0xFF2A2D33.toInt()

    /** Same thresholds and colors as the main screen's battery indicator and Charging screen ring. */
    fun ringColor(percent: Int): Int = when {
        percent <= 20 -> YELLOW
        percent >= 80 -> GREEN
        else -> WHITE
    }

    fun tile(content: VehicleTileContent, packageName: String, activityClassName: String): TileBuilders.Tile =
        TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(FRESHNESS_INTERVAL_MS)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(content, packageName, activityClassName)))
            .build()

    fun layout(
        content: VehicleTileContent,
        packageName: String,
        activityClassName: String
    ): LayoutElementBuilders.LayoutElement {
        val openApp = ModifiersBuilders.Clickable.Builder()
            .setId("open_app")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(activityClassName)
                            .build()
                    )
                    .build()
            )
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(text(content.title, 13f, GOLD, bold = true))
            .addContent(spacer(2f))
            .addContent(text(content.headline, 34f, WHITE, bold = true))
        if (content.detail.isNotBlank()) {
            column.addContent(text(content.detail, 14f, if (content.isCharging) GREEN else WHITE, bold = false))
        }
        if (content.footnote.isNotBlank()) {
            column.addContent(spacer(3f))
            column.addContent(text(content.footnote, 11f, SILVER, bold = false))
        }

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(openApp).build())
        content.batteryPercent?.let { percent ->
            root.addContent(ring(360f, TRACK))
            if (percent > 0) root.addContent(ring(360f * percent / 100f, ringColor(percent)))
        }
        return root.addContent(column.build()).build()
    }

    private fun ring(sweepDegrees: Float, color: Int): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(
                LayoutElementBuilders.ArcLine.Builder()
                    .setLength(degrees(sweepDegrees))
                    .setThickness(dp(6f))
                    .setColor(argb(color))
                    .build()
            )
            .build()

    private fun text(value: String, sizeSp: Float, color: Int, bold: Boolean): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(1)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(sizeSp))
                    .setColor(argb(color))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .build()
            )
            .build()

    private fun spacer(heightDp: Float): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Spacer.Builder().setHeight(dp(heightDp)).build()
}
