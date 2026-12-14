package com.meeqat.prayer.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed class GpsResult {
    data class Fix(val location: SavedLocation) : GpsResult()
    object Unavailable : GpsResult()
    object OutsideEgypt : GpsResult()
    /** The phone's own location switch is off: nothing can be measured until he turns it on. */
    object LocationOff : GpsResult()
}

/**
 * One-shot location fix. Needs ACCESS_COARSE/FINE_LOCATION to be granted.
 *
 * This screen hung twice on his phone, so nothing here is allowed to wait without a limit:
 * - the phone's location switch is checked first, and a phone with location off gets a clear answer at once;
 * - the last known fix is used when there is one, because an answer now beats a fresh fix that may never come;
 * - a fresh fix is bounded by [FIX_TIMEOUT_MS], and the token is cancelled when that runs out;
 * - the offline name lookup runs off the main thread, and a failure there keeps the real coordinates.
 *
 * Google Play Services is used first, but it is never the only way: a phone without it, with an outdated copy, or
 * where the fused request silently never answers falls back to the platform LocationManager for the last known fix
 * and then for one bounded single update. On a phone where only the approximate permission was granted the fix is
 * asked for at balanced accuracy, which is all that permission allows.
 */
class GpsLocator(private val context: Context) {

    private fun manager(): LocationManager? = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private fun hasFine(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasAnyPermission(): Boolean = hasFine() ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Whether the phone's location switch is on at all. */
    fun isLocationEnabled(): Boolean {
        val m = manager() ?: return false
        return if (Build.VERSION.SDK_INT >= 28) {
            m.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun lastKnown(client: com.google.android.gms.location.FusedLocationProviderClient): Location? = try {
        withTimeoutOrNull<Location?>(LAST_KNOWN_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                client.lastLocation
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(null) }
            }
        }
    } catch (t: Throwable) { null }

    @SuppressLint("MissingPermission")
    private suspend fun fresh(client: com.google.android.gms.location.FusedLocationProviderClient): Location? = try {
        withTimeoutOrNull<Location?>(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val cts = CancellationTokenSource()
                cont.invokeOnCancellation { runCatching { cts.cancel() } }
                // Approximate-only grants cannot be asked for a high-accuracy fix, and asking anyway is one of the
                // ways this request comes back with nothing.
                val priority = if (hasFine()) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                client.getCurrentLocation(priority, cts.token)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(null) }
            }
        }
    } catch (t: Throwable) { null }

    /** The newest fix the platform itself holds, without asking any provider for a new one. */
    @SuppressLint("MissingPermission")
    private fun platformLastKnown(): Location? {
        if (!hasAnyPermission()) return null
        val m = manager() ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        return providers.mapNotNull { p -> runCatching { m.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
    }

    /** One bounded single update straight from the platform, for phones where the fused request gives nothing. */
    @SuppressLint("MissingPermission")
    private suspend fun platformFresh(): Location? = try {
        withTimeoutOrNull<Location?>(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val m = manager()
                if (m == null || !hasAnyPermission()) { cont.resume(null); return@suspendCancellableCoroutine }
                val provider = when {
                    m.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    m.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    else -> null
                }
                if (provider == null) { cont.resume(null); return@suspendCancellableCoroutine }
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { m.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }
                    override fun onProviderDisabled(provider: String) {}
                    override fun onProviderEnabled(provider: String) {}
                    @Deprecated("required below API 29")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                }
                m.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                cont.invokeOnCancellation { runCatching { m.removeUpdates(listener) } }
            }
        }
    } catch (t: Throwable) { null }

    suspend fun fix(): GpsResult {
        if (!isLocationEnabled()) return GpsResult.LocationOff
        if (!hasAnyPermission()) return GpsResult.Unavailable
        // Play Services first. A phone without it, or with a copy too old to answer, throws here: that is not a
        // failure of the fix, it only means the platform path below has to do the work.
        val client = runCatching { LocationServices.getFusedLocationProviderClient(context) }.getOrNull()
        var loc: Location? = null
        if (client != null) loc = lastKnown(client) ?: fresh(client)
        if (loc == null) loc = platformLastKnown()
        if (loc == null) loc = platformFresh()
        if (loc == null) return GpsResult.Unavailable
        if (!EgyptLocations.isInEgypt(loc.latitude, loc.longitude)) return GpsResult.OutsideEgypt
        return try {
            // Display name comes from the offline places database; coordinates are always the real fix.
            withContext(Dispatchers.IO) {
                PlacesDb.load(context)
                GpsResult.Fix(PlacesDb.describeFix(loc.latitude, loc.longitude))
            }
        } catch (t: Throwable) {
            // The measured coordinates are real even if naming them failed: keep the coordinates, drop only the name.
            GpsResult.Fix(
                SavedLocation(
                    name = "موقعي الحالي",
                    governorate = "",
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    source = LocationSource.GPS
                )
            )
        }
    }

    companion object {
        /** How long a fresh fix may take before the last known one (or a retry message) is used instead. */
        const val FIX_TIMEOUT_MS = 15_000L
        /** The last known fix is asked for briefly: if it is not there quickly, a fresh one is not slower. */
        const val LAST_KNOWN_TIMEOUT_MS = 3_000L
        /** The whole attempt, from the tap to the answer: the screen may never wait longer than this. */
        const val TOTAL_BUDGET_MS = 25_000L
    }
}

