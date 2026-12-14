package com.meeqat.prayer.notify

import android.app.Application
import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * One mark for the app: the notification that appears when the adhan plays must carry the same crescent as the prayer
 * status notification, not the old dome mark it used to show.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class NotificationIconTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun smallIcon(adhanPlaying: Boolean): Int {
        val now = java.time.Instant.now()
        val e = com.meeqat.prayer.domain.AlertEvent(
            com.meeqat.prayer.domain.Prayer.FAJR, false, 0, now, now, com.meeqat.prayer.data.AlertSound.ADHAN
        )
        val n = NotificationHelper.build(
            app, e, com.meeqat.prayer.domain.PrayerCalculator.CAIRO, true, false, adhanPlaying = adhanPlaying
        )
        // The platform notification keeps the small icon as an Icon; its resId is the resource that was asked for.
        return n.smallIcon?.resId ?: 0
    }

    @Test
    fun theAdhanNotificationCarriesTheCrescent() {
        assertEquals(com.meeqat.prayer.R.drawable.ic_stat_crescent, smallIcon(adhanPlaying = true))
    }

    @Test
    fun thePlainAlertCarriesTheSameCrescent() {
        assertEquals(com.meeqat.prayer.R.drawable.ic_stat_crescent, smallIcon(adhanPlaying = false))
    }
}
