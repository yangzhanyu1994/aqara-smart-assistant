package com.aqaraassistant.app.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aqaraassistant.app.R
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun GeofenceMapPickerDialog(
    open: Boolean,
    latitude: Double,
    longitude: Double,
    radiusMeters: Float,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, Float) -> Unit,
) {
    if (!open) return
    val context = LocalContext.current
    var lat by remember(latitude, longitude) { mutableStateOf(latitude) }
    var lon by remember(latitude, longitude) { mutableStateOf(longitude) }
    var radius by remember(radiusMeters) { mutableFloatStateOf(radiusMeters.coerceIn(50f, 5000f)) }
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(16.0)
        }
    }
    val marker = remember {
        Marker(mapView).apply {
            isDraggable = true
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
    }
    val circle = remember { Polygon(mapView) }

    fun refreshOverlays() {
        val center = GeoPoint(lat, lon)
        marker.position = center
        if (!mapView.overlays.contains(marker)) mapView.overlays.add(marker)
        circle.points = circlePoints(center, radius.toDouble())
        circle.fillPaint.alpha = 48
        circle.outlinePaint.strokeWidth = 4f
        if (!mapView.overlays.contains(circle)) mapView.overlays.add(circle)
        mapView.controller.animateTo(center)
        mapView.invalidate()
    }

    LaunchedEffect(lat, lon, radius) { refreshOverlays() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_editor_map_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                    update = { view ->
                        marker.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                            override fun onMarkerDrag(marker: Marker?) = Unit
                            override fun onMarkerDragEnd(marker: Marker?) {
                                val p = marker?.position ?: return
                                lat = p.latitude
                                lon = p.longitude
                            }
                            override fun onMarkerDragStart(marker: Marker?) = Unit
                        })
                        view.setOnClickListener {
                            // tap handled via overlay
                        }
                        val receiver = object : org.osmdroid.events.MapEventsReceiver {
                            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                                p ?: return false
                                lat = p.latitude
                                lon = p.longitude
                                return true
                            }
                            override fun longPressHelper(p: GeoPoint?): Boolean = false
                        }
                        val events = org.osmdroid.views.overlay.MapEventsOverlay(receiver)
                        if (view.overlays.none { it is org.osmdroid.views.overlay.MapEventsOverlay }) {
                            view.overlays.add(0, events)
                        }
                        refreshOverlays()
                    },
                )
                Text(stringResource(R.string.manual_editor_geo_radius_m, radius.toInt()))
                Slider(
                    value = radius,
                    onValueChange = { radius = it.coerceIn(50f, 5000f) },
                    valueRange = 50f..2000f,
                )
                Text("${"%.5f".format(lat)}, ${"%.5f".format(lon)}")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(lat, lon, radius); onDismiss() }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun circlePoints(center: GeoPoint, radiusMeters: Double, steps: Int = 48): List<GeoPoint> {
    val latRad = Math.toRadians(center.latitude)
    val metersPerDegLat = 111_320.0
    val metersPerDegLon = cos(latRad) * 111_320.0
    return (0 until steps).map { i ->
        val ang = 2.0 * PI * i / steps
        val dLat = (radiusMeters * cos(ang)) / metersPerDegLat
        val dLon = (radiusMeters * sin(ang)) / metersPerDegLon
        GeoPoint(center.latitude + dLat, center.longitude + dLon)
    }
}