package com.aqaraassistant.app.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.aqaraassistant.app.storage.LocalPreferencesStore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

sealed class HomeLocationChip {
    data object Locating : HomeLocationChip()
    data object Unauthorized : HomeLocationChip()
    data object Unavailable : HomeLocationChip()
    data class Ready(val label: String) : HomeLocationChip()
}

class HomeLocationResolver(
    private val context: Context,
    private val prefs: LocalPreferencesStore,
    private val amapKey: suspend () -> String?,
) {
    suspend fun resolve(force: Boolean = false): HomeLocationChip {
        if (!hasLocationPermission()) return HomeLocationChip.Unauthorized
        val cached = prefs.cachedHomeLocation()
        if (!force && cached != null && !prefs.isHomeLocationCacheStale()) {
            return HomeLocationChip.Ready(cached)
        }
        val location = readCoarseLocation() ?: return cached?.let { HomeLocationChip.Ready(it) }
            ?: HomeLocationChip.Unavailable
        val label = reverseGeocode(location) ?: cached
        if (label != null) {
            prefs.saveHomeLocationCache(label, location.latitude, location.longitude)
            return HomeLocationChip.Ready(label)
        }
        return cached?.let { HomeLocationChip.Ready(it) } ?: HomeLocationChip.Unavailable
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun readCoarseLocation(): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!hasLocationPermission()) return null
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { lm.isProviderEnabled(it) }
        for (p in providers) {
            try {
                val last = lm.getLastKnownLocation(p)
                if (last != null && !last.isStale()) return last
            } catch (_: SecurityException) {
                return null
            }
        }
        return providers.firstNotNullOfOrNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
    }

    private fun Location.isStale(): Boolean {
        val ageMs = System.currentTimeMillis() - time
        return ageMs > MAX_LOCATION_AGE_MS
    }

    private suspend fun reverseGeocode(location: Location): String? {
        val geocoderLabel = geocoderLabel(location)
        if (!geocoderLabel.isNullOrBlank()) return geocoderLabel
        val key = amapKey().orEmpty()
        if (key.isNotBlank()) {
            return AmapRegeocodeClient.regeocodeCityDistrict(key, location.longitude, location.latitude)
        }
        return null
    }

    private suspend fun geocoderLabel(location: Location): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(location.latitude, location.longitude, 1) { addresses ->
                        val a = addresses.firstOrNull()
                        val label = a?.let {
                            HomeLocationFormats.fromGeocoderAddress(
                                it.locality,
                                it.subAdminArea,
                                it.adminArea,
                                it.subLocality,
                            )
                        }
                        if (cont.isActive) cont.resume(label)
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                geocoder.getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()?.let {
                    HomeLocationFormats.fromGeocoderAddress(
                        it.locality,
                        it.subAdminArea,
                        it.adminArea,
                        it.subLocality,
                    )
                }
            }.getOrNull()
        }
    }

    companion object {
        const val MAX_LOCATION_AGE_MS = 60 * 60 * 1000L
    }
}