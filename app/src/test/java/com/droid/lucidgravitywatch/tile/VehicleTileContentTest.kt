package com.droid.lucidgravitywatch.tile

import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.summary.VehicleSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class VehicleTileContentTest {

    private val summary = VehicleSummary(
        vehicleId = "veh-1",
        nickname = "Gravity Dream",
        batteryPercent = 78,
        rangeKm = 540.0,
        lockState = LockState.LOCKED,
        isCharging = false,
        isPluggedIn = false,
        updatedAtMs = 1_792_113_000_000L,
        reportedAtMs = 1_792_113_000_000L
    )

    @Test
    fun reportTimeIsIndependentOfCacheWrites() {
        fun label(value: VehicleSummary) = VehicleTileContent.from(value, true, true, Locale.US).footnote
        assertEquals(label(summary), label(summary.copy(updatedAtMs = summary.updatedAtMs + 60_000)))
        assertTrue(label(summary.copy(reportedAtMs = 0)).contains("Checked "))
    }

    @Test
    fun showsBatteryRangeAndLockState_inTheChosenDistanceUnit() {
        val miles = VehicleTileContent.from(
            summary, signedIn = true, useMiles = true, locale = Locale.US, nowMs = summary.reportedAtMs
        )
        assertEquals("Gravity Dream", miles.title)
        assertEquals("78%", miles.headline)
        assertEquals("336 mi", miles.detail)
        assertTrue(miles.footnote.startsWith("Locked · as of "))
        assertEquals(78, miles.batteryPercent)
        assertFalse(miles.isCharging)

        val km = VehicleTileContent.from(summary, signedIn = true, useMiles = false, locale = Locale.GERMANY)
        assertEquals("540 km", km.detail)
    }

    @Test
    fun showsChargingAndUnlocked() {
        val charging = VehicleTileContent.from(
            summary.copy(isCharging = true, isPluggedIn = true, lockState = LockState.UNLOCKED),
            signedIn = true,
            useMiles = false,
            locale = Locale.US
        )
        assertEquals("540 km · Charging", charging.detail)
        assertTrue(charging.footnote.startsWith("Unlocked · "))
        assertTrue(charging.isCharging)

        val pluggedIn = VehicleTileContent.from(
            summary.copy(isPluggedIn = true, lockState = LockState.UNKNOWN),
            signedIn = true,
            useMiles = false,
            locale = Locale.US,
            nowMs = summary.reportedAtMs
        )
        assertEquals("540 km · Plugged in", pluggedIn.detail)
        assertTrue(pluggedIn.footnote.startsWith("as of "))
    }

    @Test
    fun saysWhatToDo_whenThereIsNothingToShow() {
        val signedOut = VehicleTileContent.from(summary, signedIn = false, useMiles = true)
        assertEquals("Not signed in", signedOut.detail)
        assertEquals("--", signedOut.headline)
        assertNull(signedOut.batteryPercent)

        val noData = VehicleTileContent.from(null, signedIn = true, useMiles = true)
        assertEquals("No car data yet", noData.detail)
        assertNull(noData.batteryPercent)
    }

    @Test
    fun tile_buildsForEveryKindOfContent_andAsksToBeRefreshed() {
        val contents = listOf(
            VehicleTileContent.from(summary, signedIn = true, useMiles = true, locale = Locale.US),
            VehicleTileContent.from(summary.copy(batteryPercent = 0), signedIn = true, useMiles = true),
            VehicleTileContent.from(summary.copy(batteryPercent = 100, isCharging = true), signedIn = true, useMiles = false),
            VehicleTileContent.from(null, signedIn = true, useMiles = true),
            VehicleTileContent.from(null, signedIn = false, useMiles = true)
        )
        for (content in contents) {
            val tile = VehicleTileRenderer.tile(content, "com.droid.wearoslucidwatch", "com.example.MainActivity")
            assertEquals(VehicleTileRenderer.RESOURCES_VERSION, tile.resourcesVersion)
            assertEquals(VehicleTileRenderer.FRESHNESS_INTERVAL_MS, tile.freshnessIntervalMillis)
            assertNotNull(tile.tileTimeline)
            assertEquals(1, tile.tileTimeline!!.timelineEntries.size)
        }
    }

    @Test
    fun ringColour_matchesMainScreenAndChargingRingThresholds() {
        val yellow = 0xFFFFEA00.toInt()
        val white = 0xFFFFFFFF.toInt()
        val auroraGreen = 0xFF32D74B.toInt()
        assertEquals(yellow, VehicleTileRenderer.ringColor(0))
        assertEquals(yellow, VehicleTileRenderer.ringColor(20))
        assertEquals(white, VehicleTileRenderer.ringColor(21))
        assertEquals(white, VehicleTileRenderer.ringColor(79))
        assertEquals(auroraGreen, VehicleTileRenderer.ringColor(80))
        assertEquals(auroraGreen, VehicleTileRenderer.ringColor(100))
    }


    @Test
    fun readingFromAnotherDay_showsItsDate() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val friday = java.util.GregorianCalendar(utc).apply {
            clear()
            set(2026, java.util.Calendar.OCTOBER, 15, 19, 50, 0)
        }.timeInMillis
        val sameDay = friday + 3 * 3_600_000L
        val threeDaysOn = friday + 3 * 86_400_000L
        // Newer Java versions put a narrow no-break space before AM/PM.
        fun String.plainSpaces() = replace('\u202f', ' ')

        assertEquals("7:50 PM", formatReadingTime(friday, sameDay, Locale.US, utc).plainSpaces())
        val oldTime = formatReadingTime(friday, threeDaysOn, Locale.US, utc)
        assertTrue(oldTime.startsWith("10/15/"))
        for (locale in listOf(Locale.FRANCE, Locale.GERMANY, Locale.forLanguageTag("es-ES"))) {
            val date = formatReadingTime(friday, threeDaysOn, locale, utc)
            assertTrue(date, date.startsWith("15"))
            assertTrue(date, date.contains("26"))
        }

        // A sleeping car's last report can be days old; the tile must not read as today's.
        val old = VehicleTileContent.from(
            summary.copy(reportedAtMs = friday, updatedAtMs = threeDaysOn),
            signedIn = true,
            useMiles = true,
            locale = Locale.US,
            nowMs = threeDaysOn,
            timeZone = utc
        )
        assertEquals("Locked · $oldTime", old.footnote)
        // Short enough for the chord of a 192 dp round screen at that height (about 26 letters).
        assertTrue(old.footnote.length <= 26)
    }
}
