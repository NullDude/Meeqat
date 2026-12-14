package com.meeqat.prayer.data

import android.content.Context
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The location screen hung twice on a real phone. These tests hold the parts of the fix that decide the answer
 * before any location request is made, so a phone with location off, or a request that never answers, ends in a
 * message instead of a spinner.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class GpsLocatorTest {

    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun manager() = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Test
    fun locationOffIsReportedAtOnceInsteadOfWaiting() = runBlocking {
        shadowOf(manager()).setLocationEnabled(false)
        val r = withTimeout(5_000) { GpsLocator(ctx).fix() }
        assertEquals(GpsResult.LocationOff, r)
    }

    @Test
    fun locationSwitchIsReadFromTheSystem() {
        shadowOf(manager()).setLocationEnabled(false)
        assertTrue(!GpsLocator(ctx).isLocationEnabled())
        shadowOf(manager()).setLocationEnabled(true)
        assertTrue(GpsLocator(ctx).isLocationEnabled())
    }

    /**
     * The fused provider is not the only source: on a phone where it gives nothing (no Play Services, an outdated
     * copy, or a request that never answers) the platform's own last known fix has to be used, not a failure.
     */
    @Test
    fun platformLastKnownFixIsUsedWhenTheFusedProviderGivesNothing() = runBlocking {
        shadowOf(ctx).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(manager()).setLocationEnabled(true)
        val cairo = android.location.Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 30.0444
            longitude = 31.2357
            time = System.currentTimeMillis()
        }
        shadowOf(manager()).setLastKnownLocation(LocationManager.GPS_PROVIDER, cairo)
        val r = withTimeout(GpsLocator.LAST_KNOWN_TIMEOUT_MS + GpsLocator.FIX_TIMEOUT_MS + 5_000L) {
            GpsLocator(ctx).fix()
        }
        assertTrue("expected a fix from the platform's last known one, got $r", r is GpsResult.Fix)
        val loc = (r as GpsResult.Fix).location
        assertEquals(30.0444, loc.latitude, 1e-3)
        assertEquals(31.2357, loc.longitude, 1e-3)
    }

    /** Without the permission nothing is asked at all: no provider request, no waiting, straight to the manual path. */
    @Test
    fun withoutLocationPermissionThereIsNoRequestAtAll() = runBlocking {
        shadowOf(ctx).denyPermissions(
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        )
        shadowOf(manager()).setLocationEnabled(true)
        shadowOf(manager()).setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            android.location.Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 30.0444
                longitude = 31.2357
            }
        )
        val started = System.currentTimeMillis()
        val r = withTimeout(2_000) { GpsLocator(ctx).fix() }
        assertEquals(GpsResult.Unavailable, r)
        assertTrue("returned after ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 1_000)
    }

    /** Every wait in the locator is bounded, and the whole attempt is bounded too. */
    @Test
    fun everyWaitHasALimitAndTheAttemptIsLongerThanItsParts() {
        assertTrue(GpsLocator.FIX_TIMEOUT_MS in 1..30_000)
        assertTrue(GpsLocator.LAST_KNOWN_TIMEOUT_MS in 1..GpsLocator.FIX_TIMEOUT_MS)
        assertTrue(GpsLocator.TOTAL_BUDGET_MS > GpsLocator.FIX_TIMEOUT_MS)
    }
}
