package com.meeqat.prayer.notify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The test adhan: it must start the real service with a fake event (not a preview player), write the same lines the
 * shipped app writes, and stop through the same stop the playing notification sends.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class AdhanTestTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagLog.clear(app)
    }

    @Test
    fun itStartsTheRealServiceWithAFakeEvent() {
        val i = AdhanTest.startIntent(app)
        assertTrue("the service must know this is a test", i.getBooleanExtra(AdhanTest.EXTRA_TEST, false))
        assertEquals("FAJR", i.getStringExtra(AlertReceiver.EXTRA_PRAYER))
        assertEquals("ADHAN", i.getStringExtra(AlertReceiver.EXTRA_SOUND))
        assertFalse("a test adhan is never an iqama", i.getBooleanExtra(AlertReceiver.EXTRA_IQAMA, true))
        assertEquals(AdhanService::class.java.name, i.component?.className)
    }

    @Test
    fun theStopButtonSendsTheSameStopTheNotificationDoes() {
        assertEquals(NotificationHelper.ACTION_STOP_ADHAN, AdhanTest.stopIntent(app).action)
        AdhanTest.stop(app)
        assertTrue(DiagLog.lines(app).any { it.contains("test_adhan_stopped") })
    }

    @Test
    fun startingWritesTheLineTheShippedAppWrites() {
        AdhanTest.start(app)
        val line = DiagLog.lines(app).first { it.contains("test_adhan_started") }
        assertTrue(line, Regex("^\\d{2}:\\d{2}:\\d{2}\\.\\d{3}  test_adhan_started  \\|  ").containsMatchIn(line))
        assertTrue(line, line.contains("prayer=FAJR"))
        assertTrue(line, line.contains("تجربة يدوية"))
    }

    @Test
    fun aPreviewPlayerIsSilencedByTheSameStop() {
        // No file: the preview reports failure and leaves nothing playing, and the stop must still be harmless.
        var failed = false
        com.meeqat.prayer.ui.AdhanPreview.play(app, "k", android.net.Uri.parse("file:///nope.mp3")) { failed = true }
        assertTrue(failed)
        assertFalse(com.meeqat.prayer.ui.AdhanPreview.playing())
        assertNull(com.meeqat.prayer.ui.AdhanPreview.playingKey)
        AdhanTest.stop(app)
        com.meeqat.prayer.ui.AdhanPreview.stop()
        assertNull(com.meeqat.prayer.ui.AdhanPreview.playingKey)
    }
}
