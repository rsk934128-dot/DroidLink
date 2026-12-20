package com.example

import com.example.service.MacroScheduleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MacroScheduleTest {

    @Test
    fun sanitizeAndRoundTrip_validatesAndClampsFields() {
        assertNull(MacroScheduleStore.sanitizeSchedule(null, "", "Bad", "daily"))

        val sch = MacroScheduleStore.sanitizeSchedule(
            id = "sch_1!",
            macroId = "preset_health",
            macroName = "  Health Check  ",
            mode = "interval",
            dailyTime = "99:99",
            intervalMinutes = 5, // clamped to MIN_INTERVAL_MIN (15)
            enabled = true,
            lastRunAt = 1000L,
            lastRunStatus = "ok"
        )
        assertNotNull(sch)
        assertEquals("sch_1", sch!!.id)
        assertEquals("Health Check", sch.macroName)
        assertEquals("09:00", sch.dailyTime)
        assertEquals(15, sch.intervalMinutes)
        assertEquals("OK", sch.lastRunStatus)

        val json = MacroScheduleStore.toJsonString(listOf(sch))
        val parsed = MacroScheduleStore.parseFromJson(json)
        assertEquals(1, parsed.size)
        assertEquals("preset_health", parsed.first().macroId)

        val toggled = MacroScheduleStore.toggleEnabled(parsed, "sch_1", false, nowMs = 5000L)
        assertFalse(toggled.first().enabled)

        val removed = MacroScheduleStore.remove(toggled, "sch_1")
        assertTrue(removed.isEmpty())
    }

    @Test
    fun isDueNow_handlesDailyGraceWindowAndSameDayGuard() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 20, 9, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val at0905 = cal.timeInMillis

        val daily = MacroScheduleStore.sanitizeSchedule(
            id = "d1",
            macroId = "preset_health",
            macroName = "Health",
            mode = "daily",
            dailyTime = "09:00",
            enabled = true,
            lastRunAt = 0L
        )!!
        assertTrue(MacroScheduleStore.isDueNow(daily, at0905, tz))

        // Already ran earlier same day -> false
        val ranToday = daily.copy(lastRunAt = at0905 - 2 * 60_000L)
        assertFalse(MacroScheduleStore.isDueNow(ranToday, at0905, tz))

        // Past grace window (09:15 > 09:10) -> false
        val at0915 = at0905 + 10 * 60_000L
        assertFalse(MacroScheduleStore.isDueNow(daily, at0915, tz))

        // Disabled -> false
        assertFalse(MacroScheduleStore.isDueNow(daily.copy(enabled = false), at0905, tz))
    }

    @Test
    fun isDueNow_handlesIntervalSchedule() {
        val interval = MacroScheduleStore.sanitizeSchedule(
            id = "i1",
            macroId = "preset_boost_sync",
            macroName = "Boost",
            mode = "interval",
            intervalMinutes = 30,
            enabled = true,
            lastRunAt = 1_000_000L
        )!!
        assertFalse(MacroScheduleStore.isDueNow(interval, 1_000_000L + 29 * 60_000L))
        assertTrue(MacroScheduleStore.isDueNow(interval, 1_000_000L + 30 * 60_000L))
    }
}
