package com.meeqat.prayer.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate

/**
 * preview3's mode: الفجر الصادق from 16.3 degrees below the horizon, with the fixed table not read at all.
 * The expected minute comes from an independent calculation (the same solar formulas rewritten outside the app),
 * not from the app's own output.
 */
class SadiqAngleTest {

    @After fun reset() { SadiqMode.angleBelowHorizon = null }

    private fun sadiq(date: LocalDate): String {
        val d = PrayerCalculator.calculate(30.0444, 31.2357, date, PrayerCalculator.CAIRO, AsrMethod.SHAFII)
        return "%02d:%02d".format(d.fajr.hour, d.fajr.minute)
    }

    @Test fun byAngleGivesTheIndependentlyCalculatedMinute() {
        SadiqMode.angleBelowHorizon = -16.3
        assertEquals("05:20", sadiq(LocalDate.of(2026, 12, 5)))
        assertEquals("05:17", sadiq(LocalDate.of(2026, 12, 1)))
        assertEquals("05:23", sadiq(LocalDate.of(2026, 12, 10)))
    }

    @Test fun theDefaultIsTheAngleAndADifferentAngleGivesADifferentTime() {
        assertEquals(-16.3, SadiqMode.angleBelowHorizon!!, 1e-9)
        val atDefault = sadiq(LocalDate.of(2026, 12, 5))
        SadiqMode.angleBelowHorizon = -19.5
        assertNotEquals("a different angle must give a different time", atDefault, sadiq(LocalDate.of(2026, 12, 5)))
        SadiqMode.angleBelowHorizon = -16.3
    }
}
