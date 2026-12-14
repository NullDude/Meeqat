package com.meeqat.prayer.notify

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meeqat.prayer.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/**
 * The persistent status notification as the phone draws it, on the surface the system puts under a notification: light on
 * a light phone, dark on a dark one. The card itself carries no background, so the surface is painted here with the
 * colour each mode uses, and the real RemoteViews are drawn on top of it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ar-rEG-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusNotificationShotsTest {

    private val ctx: Application get() = ApplicationProvider.getApplicationContext()

    private fun model() = StatusModel(
        next = com.meeqat.prayer.domain.Prayer.DHUHR,
        isTomorrow = false,
        remainingText = "54:11",
        title = "الجمعة · ١١:٥٠ ص",
        hijri = "٥ رجب ١٤٤٨ هـ",
        nextChangeMs = Instant.now().toEpochMilli() + 3_251_000
    )

    private fun shot(night: Boolean, layout: Int, name: String, heightDp: Int) {
        // The big layout has its own ids; handing it the compact ones sets nothing and draws an empty card, which is
        // exactly the blank picture this test produced the first time.
        val big = layout == R.layout.notif_status_big
        val rv = StatusCard.views(
            ctx, night, model(), layout,
            if (big) R.id.notif_mark_big else R.id.notif_mark,
            if (big) R.id.notif_word_big else R.id.notif_word,
            if (big) R.id.notif_countdown_big else R.id.notif_countdown,
            if (big) R.id.notif_prayer_big else R.id.notif_prayer,
            if (big) R.id.notif_hijri_big else R.id.notif_hijri
        )
        val v = rv.apply(ctx, null)
        val d = ctx.resources.displayMetrics.density
        val w = (380 * d).toInt()
        val h = (heightDp * d).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // The surface the system draws: white in light mode, #1E1E1E in dark, which is what the contrast test measures.
        canvas.drawColor(if (night) 0xFF1E1E1E.toInt() else Color.WHITE)
        v.draw(canvas)
        val dir = File("build/outputs/vc10").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("VC10SHOT $name ${bmp.width}x${bmp.height}")
    }

    @Test fun lightCompact() = shot(false, R.layout.notif_status, "notif-light-compact", 72)

    @Test fun lightExpanded() = shot(false, R.layout.notif_status_big, "notif-light-expanded", 150)

    @Test fun darkCompact() = shot(true, R.layout.notif_status, "notif-dark-compact", 72)

    @Test fun darkExpanded() = shot(true, R.layout.notif_status_big, "notif-dark-expanded", 150)
}
