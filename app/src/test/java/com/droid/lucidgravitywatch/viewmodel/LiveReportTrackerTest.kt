package com.droid.lucidgravitywatch.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveReportTrackerTest {
    private var now = 1_000_000L
    private val tracker = LiveReportTracker { now }

    @Test
    fun advancedWithin_isTrueOnlyAfterANewReportWasSeen_andLapsesWithWatchTime() {
        // The first report read is not a new one: nothing is known of when the car sent it.
        assertFalse(tracker.observe("car", 500_000L))
        assertFalse(tracker.advancedWithin(15_000L))

        now += 3_000L
        tracker.observe("car", 503_000L)
        assertTrue(tracker.advancedWithin(15_000L))

        // The same report again, read after read: the car has stopped sending.
        now += 15_000L
        tracker.observe("car", 503_000L)
        assertTrue(tracker.advancedWithin(15_000L))
        now += 1L
        tracker.observe("car", 503_000L)
        assertFalse(tracker.advancedWithin(15_000L))

        now += 3_000L
        tracker.observe("car", 521_000L)
        assertTrue(tracker.advancedWithin(15_000L))
    }

    @Test
    fun advancedWithin_startsOverWithAnotherCar() {
        tracker.observe("car", 500_000L)
        now += 3_000L
        tracker.observe("car", 503_000L)
        assertTrue(tracker.advancedWithin(15_000L))

        tracker.observe("other", 900_000L)
        assertFalse(tracker.advancedWithin(15_000L))
    }

    @Test
    fun unchangedFor_countsFromTheReadThatFirstShowedTheNewestReport() {
        assertEquals(0L, tracker.unchangedForMs())
        tracker.observe("car", 500_000L)
        assertEquals(0L, tracker.unchangedForMs())

        // Read again and again without a new one: the time adds up, also across a long pause.
        now += 3_000L
        tracker.observe("car", 500_000L)
        assertEquals(3_000L, tracker.unchangedForMs())
        now += 60_000L
        tracker.observe("car", 500_000L)
        assertEquals(63_000L, tracker.unchangedForMs())

        // A new report starts it over, however old that report is by its own time.
        now += 3_000L
        tracker.observe("car", 500_001L)
        assertEquals(0L, tracker.unchangedForMs())
        now += 4_000L
        assertEquals(4_000L, tracker.unchangedForMs())
    }

    @Test
    fun advancedAtLastRead_saysWhetherTheLastReadBroughtANewReport() {
        assertFalse(tracker.advancedAtLastRead)
        tracker.observe("car", 500_000L)
        // The first report seen is not a new one: there was none before it to be newer than.
        assertFalse(tracker.advancedAtLastRead)
        now += 3_000L
        tracker.observe("car", 503_000L)
        assertTrue(tracker.advancedAtLastRead)
        now += 3_000L
        tracker.observe("car", 503_000L)
        assertFalse(tracker.advancedAtLastRead)
        now += 3_000L
        tracker.observe("other", 900_000L)
        assertFalse(tracker.advancedAtLastRead)
    }
}
