package com.meeqat.prayer.ui

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.notify.DiagLog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The internal log itself: what it keeps and what one dump of it carries. The screen that used to show it is not
 * part of this build, so nothing here touches the UI.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class DiagLogActionsTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun seed(count: Int = 60) {
        DiagLog.clear(ctx)
        for (i in 1..count) DiagLog.add(ctx, "seed", "n=$i")
    }

    @Test
    fun theWholeLogIsOneTextBlockNotATail() {
        seed(60)
        val dump = DiagLog.dump(ctx)
        assertTrue("dump should start with the log title", dump.startsWith("ميقات - سجل التشخيص"))
        for (i in 1..60) assertTrue("line n=$i missing from the dump", dump.contains("n=$i"))
        assertTrue("the log should hold every seeded line", DiagLog.lines(ctx).size >= 60)
    }
}
