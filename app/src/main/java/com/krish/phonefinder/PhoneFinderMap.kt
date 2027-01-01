package com.krish.phonefinder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color as AndroidColor
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.Polyline
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private fun createPhoneMarkerIcon(context: Context, color: Int): Icon {
    val bitmap = Bitmap.createBitmap(64, 80, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    val pin = Path().apply {
        moveTo(32f, 78f)
        cubicTo(26f, 66f, 8f, 45f, 8f, 29f)
        arcTo(8f, 5f, 56f, 53f, 180f, 180f, false)
        cubicTo(56f, 45f, 38f, 66f, 32f, 78f)
        close()
    }
    canvas.drawPath(pin, paint)

    paint.color = AndroidColor.WHITE
    canvas.drawCircle(32f, 29f, 9f, paint)

    return IconFactory.getInstance(context).fromBitmap(bitmap)
}

private fun createCombinedPhoneMarkerIcon(context: Context): Icon {
    val bitmap = Bitmap.createBitmap(88, 80, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun drawPin(centerX: Float, color: Int) {
        paint.color = color
        val pin = Path().apply {
            moveTo(centerX, 78f)
            cubicTo(centerX - 7f, 64f, centerX - 19f, 47f, centerX - 19f, 29f)
            arcTo(centerX - 19f, 10f, centerX + 19f, 48f, 180f, 180f, false)
            cubicTo(centerX + 19f, 47f, centerX + 7f, 64f, centerX, 78f)
            close()
        }
        canvas.drawPath(pin, paint)
        paint.color = AndroidColor.WHITE
        canvas.drawCircle(centerX, 29f, 7f, paint)
    }

    drawPin(28f, AndroidColor.rgb(52, 120, 246))
    drawPin(60f, AndroidColor.rgb(18, 184, 134))
    return IconFactory.getInstance(context).fromBitmap(bitmap)
}

private fun distanceBetweenMeters(
    latitude1: Double,
    longitude1: Double,
    latitude2: Double,
    longitude2: Double
): Double {
    val earthRadius = 6_371_000.0
    val dLat = Math.toRadians(latitude2 - latitude1)
    val dLon = Math.toRadians(longitude2 - longitude1)
    val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(latitude1)) *
            kotlin.math.cos(Math.toRadians(latitude2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
    return earthRadius * 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
}

data class PhoneFinderMapPoint(
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long,
    val source: String,
    val accuracyMeters: Double? = null
)

private data class PlaceResult(
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

private suspend fun searchPhotonPlaces(
    query: String
): List<PlaceResult> = withContext(Dispatchers.IO) {

    val encodedQuery = URLEncoder.encode(query, "UTF-8")
    val url = URL(
        "https://photon.komoot.io/api/?q=$encodedQuery&limit=8&lang=en"
    )

    val connection = url.openConnection() as HttpURLConnection

    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.setRequestProperty("User-Agent", "PhoneFinder/1.0")

        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw Exception("Search server unavailable")
        }

        val response = connection.inputStream
            .bufferedReader()
            .use { it.readText() }

        val json = JSONObject(response)
        val features = json.optJSONArray("features")
            ?: return@withContext emptyList()

        val results = mutableListOf<PlaceResult>()

        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val properties = feature.optJSONObject("properties") ?: continue
            val geometry = feature.optJSONObject("geometry") ?: continue
            val coordinates = geometry.optJSONArray("coordinates") ?: continue

            if (coordinates.length() < 2) continue

            val longitude = coordinates.optDouble(0, Double.NaN)
            val latitude = coordinates.optDouble(1, Double.NaN)

            if (!latitude.isFinite() || !longitude.isFinite()) continue

            val name = properties.optString("name")
                .takeIf { it.isNotBlank() }
                ?: properties.optString("street")
                    .takeIf { it.isNotBlank() }
                ?: properties.optString("city")
                    .takeIf { it.isNotBlank() }
                ?: continue

            val addressParts = listOf(
                properties.optString("housenumber"),
                properties.optString("street"),
                properties.optString("city"),
                properties.optString("district"),
                properties.optString("state"),
                properties.optString("country")
            ).filter { it.isNotBlank() }.distinct()

            results.add(
                PlaceResult(
                    name = name,
                    address = addressParts.joinToString(", "),
                    latitude = latitude,
                    longitude = longitude
                )
            )
        }

        results

    } finally {
        connection.disconnect()
    }
}

private data class DrivingRoute(
    val points: List<LatLng>,
    val distanceKm: Double,
    val durationMinutes: Double
)

private suspend fun fetchDrivingRoute(
    startLatitude: Double,
    startLongitude: Double,
    endLatitude: Double,
    endLongitude: Double
): DrivingRoute = withContext(Dispatchers.IO) {
    val url = URL(
        "https://router.project-osrm.org/route/v1/driving/" +
            "$startLongitude,$startLatitude;$endLongitude,$endLatitude?overview=full&geometries=geojson"
    )
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 12000
        connection.readTimeout = 15000
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val route = JSONObject(body).optJSONArray("routes")?.optJSONObject(0)
            ?: throw Exception("No driving route found for this destination.")
        val coordinates = route.optJSONObject("geometry")?.optJSONArray("coordinates")
            ?: throw Exception("Route geometry is unavailable.")
        val points = (0 until coordinates.length()).mapNotNull { index ->
            val pair = coordinates.optJSONArray(index) ?: return@mapNotNull null
            if (pair.length() < 2) return@mapNotNull null
            val longitude = pair.optDouble(0, Double.NaN)
            val latitude = pair.optDouble(1, Double.NaN)
            if (!latitude.isFinite() || !longitude.isFinite()) null
            else LatLng(latitude, longitude)
        }
        if (points.size < 2) throw Exception("The route could not be drawn.")
        DrivingRoute(
            points = points,
            distanceKm = route.optDouble("distance") / 1000.0,
            durationMinutes = route.optDouble("duration") / 60.0
        )
    } finally {
        connection.disconnect()
    }
}

@Composable
fun PhoneFinderMap(
    localLatitude: Double?,
    localLongitude: Double?,
    remoteLatitude: Double?,
    remoteLongitude: Double?,
    locationHistory: List<PhoneFinderMapPoint> = emptyList(),
    isTracking: Boolean,
    isDark: Boolean,
    isPreview: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).also { it.onCreate(null) }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }

    var localMarker by remember { mutableStateOf<Marker?>(null) }
    var remoteMarker by remember { mutableStateOf<Marker?>(null) }
    var combinedMarker by remember { mutableStateOf<Marker?>(null) }
    var historyPolyline by remember { mutableStateOf<Polyline?>(null) }
    var remoteCameraAdjusted by remember { mutableStateOf(false) }
    var searchMarker by remember { mutableStateOf<Marker?>(null) }

    val localMarkerIcon = remember(context) {
        createPhoneMarkerIcon(context, AndroidColor.rgb(52, 120, 246))
    }
    val remoteMarkerIcon = remember(context) {
        createPhoneMarkerIcon(context, AndroidColor.rgb(18, 184, 134))
    }
    val combinedMarkerIcon = remember(context) {
        createCombinedPhoneMarkerIcon(context)
    }

    var cameraInitialized by remember { mutableStateOf(false) }
    var is3DMode by remember { mutableStateOf(false) }
    var isSatelliteMode by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var selectedPlace by remember { mutableStateOf<String?>(null) }
    var selectedPlaceCoordinates by remember { mutableStateOf<LatLng?>(null) }
    var navigationPolyline by remember { mutableStateOf<Polyline?>(null) }
    var routeSummary by remember { mutableStateOf<String?>(null) }
    var routeLoading by remember { mutableStateOf(false) }

    val searchCardColor = if (isDark) {
        Color(0xFF182438)
    } else {
        Color.White
    }

    val searchTextColor = if (isDark) {
        Color.White
    } else {
        Color(0xFF172033)
    }

    val hasPhoneLocation =
        (localLatitude != null && localLongitude != null) ||
                (remoteLatitude != null && remoteLongitude != null)

    DisposableEffect(mapView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        if (lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
        }

        if (lifecycleOwner.lifecycle.currentState
                .isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    fun performSearch() {
        if (searchQuery.isBlank()) {
            searchError = "Enter a shop, road or area name"
            return
        }

        searchLoading = true
        searchError = null
        searchResults = emptyList()

        scope.launch {
            try {
                searchResults = searchPhotonPlaces(searchQuery.trim())

                if (searchResults.isEmpty()) {
                    searchError = "No places found. Try another name."
                }
            } catch (e: Exception) {
                searchError = "Search failed. Check your internet connection."
                Log.e("PhoneFinderSearch", "Search failed", e)
            } finally {
                searchLoading = false
            }
        }
    }

    fun requestDestinationRoute() {
        val startLat = localLatitude
        val startLon = localLongitude
        val destination = selectedPlaceCoordinates
        if (startLat == null || startLon == null || destination == null) {
            routeSummary = "Current phone location or destination is unavailable."
            return
        }
        routeLoading = true
        routeSummary = "Finding the best driving route…"
        scope.launch {
            try {
                val route = fetchDrivingRoute(
                    startLat, startLon, destination.latitude, destination.longitude
                )
                val currentMap = map
                if (currentMap != null && styleLoaded) {
                    navigationPolyline?.let { currentMap.removePolyline(it) }
                    navigationPolyline = currentMap.addPolyline(
                        PolylineOptions()
                            .addAll(route.points)
                            .color(AndroidColor.rgb(40, 125, 245))
                            .width(6f)
                            .alpha(0.95f)
                    )
                    currentMap.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(destination, 14.0),
                        900
                    )
                }
                routeSummary = "Driving route • ${"%.1f".format(route.distanceKm)} km • " +
                    "${route.durationMinutes.toInt()} min (estimate)"
            } catch (error: Exception) {
                routeSummary = error.message ?: "Could not calculate driving route."
            } finally {
                routeLoading = false
            }
        }
    }

    Box(modifier = modifier) {

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { view ->
                view.getMapAsync { mapLibreMap ->
                    if (map == null) {
                        map = mapLibreMap
                        // Use the previously tested Liberty vector style as the default.
                        // It keeps street labels sharp and supports the existing 3D building view.
                        // Satellite imagery was too soft at street level in the current hybrid style.
                        mapLibreMap.setStyle("https://tiles.openfreemap.org/styles/liberty") { style ->
                            try {
                                val mapTilerKey = BuildConfig.MAPTILER_API_KEY.trim()
                                val labelLayerId = style.layers
                                    .firstOrNull {
                                        it is org.maplibre.android.style.layers.SymbolLayer
                                    }?.id

                                // Optional satellite imagery is an overlay on the existing
                                // street style, so labels, phone markers and tracking stay intact.
                                if (mapTilerKey.isNotEmpty() &&
                                    style.getSource("phonefinder-satellite-source") == null
                                ) {
                                    style.addSource(
                                        RasterSource(
                                            "phonefinder-satellite-source",
                                            "https://api.maptiler.com/tiles/satellite-v2/tiles.json?key=$mapTilerKey",
                                            256
                                        )
                                    )
                                    val satelliteLayer = RasterLayer(
                                        "phonefinder-satellite-layer",
                                        "phonefinder-satellite-source"
                                    )
                                    satelliteLayer.setProperties(
                                        PropertyFactory.rasterOpacity(1f),
                                        PropertyFactory.rasterResampling("nearest"),
                                        PropertyFactory.visibility(Property.NONE)
                                    )
                                    if (labelLayerId != null) {
                                        style.addLayerBelow(satelliteLayer, labelLayerId)
                                    } else {
                                        style.addLayer(satelliteLayer)
                                    }
                                }

                                // Liberty provides building footprints with real OSM heights.
                                // Extrude only features with real height metadata; do not invent
                                // a uniform height for buildings whose data is unknown.
                                if (style.getSource("openmaptiles") != null &&
                                    style.getLayer("phonefinder-buildings-3d") == null
                                ) {
                                    val buildings3d = FillExtrusionLayer(
                                        "phonefinder-buildings-3d",
                                        "openmaptiles"
                                    )
                                    buildings3d.sourceLayer = "building"
                                    buildings3d.setFilter(
                                        Expression.all(
                                            Expression.has("render_height"),
                                            Expression.has("render_min_height")
                                        )
                                    )
                                    buildings3d.minZoom = 15f
                                    buildings3d.setProperties(
                                        PropertyFactory.fillExtrusionColor("#c9d1d9"),
                                        PropertyFactory.fillExtrusionHeight(
                                            Expression.get("render_height")
                                        ),
                                        PropertyFactory.fillExtrusionBase(
                                            Expression.get("render_min_height")
                                        ),
                                        PropertyFactory.fillExtrusionOpacity(0.92f),
                                        PropertyFactory.visibility(Property.NONE)
                                    )
                                    if (labelLayerId != null) {
                                        style.addLayerBelow(buildings3d, labelLayerId)
                                    } else {
                                        style.addLayer(buildings3d)
                                    }
                                }
                            } catch (error: Exception) {
                                Log.e("PhoneFinderMap", "Could not configure enhanced map layers", error)
                            }
                            styleLoaded = true
                        }
                    }
                }
            }
        )

        LaunchedEffect(
            map,
            styleLoaded,
            localLatitude,
            localLongitude,
            remoteLatitude,
            remoteLongitude,
            locationHistory,
            isTracking
        ) {
            val currentMap = map ?: return@LaunchedEffect
            if (!styleLoaded) return@LaunchedEffect

            val hasLocal = localLatitude != null && localLongitude != null
            val hasRemote = remoteLatitude != null && remoteLongitude != null
            historyPolyline?.let { currentMap.removePolyline(it) }
            historyPolyline = null
            val orderedHistory = locationHistory
                .filter { it.latitude.isFinite() && it.longitude.isFinite() &&
                    it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
                .sortedBy { it.timestamp }

            // Community Relay sightings are finder-phone detection locations, not
            // a continuous route travelled by the lost phone. Never connect them
            // with a polyline or render every repeated sighting as a map pin.

            // Draw movement only from direct GPS samples uploaded by the lost phone.
            // Ignore tiny GPS jitter so the path does not become a dense zig-zag.
            val liveHistory = orderedHistory.filter { it.source == "LIVE" }
            val liveRoutePoints = mutableListOf<LatLng>()
            liveHistory.forEachIndexed { index, point ->
                val candidate = LatLng(point.latitude, point.longitude)
                val previous = liveRoutePoints.lastOrNull()
                val isLatest = index == liveHistory.lastIndex
                if (previous == null ||
                    distanceBetweenMeters(
                        previous.latitude, previous.longitude,
                        candidate.latitude, candidate.longitude
                    ) >= 12.0 || isLatest
                ) {
                    if (previous == null ||
                        previous.latitude != candidate.latitude ||
                        previous.longitude != candidate.longitude
                    ) {
                        liveRoutePoints.add(candidate)
                    }
                }
            }

            // Do not draw a historical trail on the general Map tab yet.
            // A continuous route will be added with the verified live-tracking feed.
            val latestHistoryPoint = orderedHistory.lastOrNull()
            val latestSourceLabel = when (latestHistoryPoint?.source) {
                "LIVE" -> "Direct GPS from Lost Phone"
                "RELAY" -> "Approximate location reported by a nearby finder"
                else -> "Location received through Phone Finder"
            }
            val phonesAreTogether = hasLocal && hasRemote &&
                    distanceBetweenMeters(
                        localLatitude!!, localLongitude!!,
                        remoteLatitude!!, remoteLongitude!!
                    ) < 20.0

            if (phonesAreTogether) {
                localMarker?.let { currentMap.removeMarker(it) }
                remoteMarker?.let { currentMap.removeMarker(it) }
                localMarker = null
                remoteMarker = null

                val sharedPosition = LatLng(
                    (localLatitude!! + remoteLatitude!!) / 2.0,
                    (localLongitude!! + remoteLongitude!!) / 2.0
                )
                if (combinedMarker == null) {
                    combinedMarker = currentMap.addMarker(
                        MarkerOptions()
                            .position(sharedPosition)
                            .title("Both phones are in this area")
                            .snippet("Blue = My Phone  •  Green = Connected Phone")
                            .icon(combinedMarkerIcon)
                    )
                } else {
                    combinedMarker?.position = sharedPosition
                }
            } else {
                combinedMarker?.let { currentMap.removeMarker(it) }
                combinedMarker = null

                if (hasLocal) {
                    val position = LatLng(localLatitude!!, localLongitude!!)
                    if (localMarker == null) {
                        localMarker = currentMap.addMarker(
                            MarkerOptions()
                                .position(position)
                                .title("My Phone")
                                .snippet("This device")
                                .icon(localMarkerIcon)
                        )
                    } else {
                        localMarker?.position = position
                    }
                }

                if (hasRemote) {
                    val position = LatLng(remoteLatitude!!, remoteLongitude!!)
                    if (remoteMarker == null) {
                        remoteMarker = currentMap.addMarker(
                            MarkerOptions()
                                .position(position)
                                .title("Lost Phone — latest location")
                                .snippet(latestSourceLabel)
                                .icon(remoteMarkerIcon)
                        )
                    } else {
                        remoteMarker?.position = position
                        remoteMarker?.snippet = latestSourceLabel
                    }
                } else {
                    remoteMarker?.let { currentMap.removeMarker(it) }
                    remoteMarker = null
                }
            }

            currentMap.setOnMarkerClickListener { clickedMarker ->
                currentMap.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        clickedMarker.position,
                        19.0
                    ),
                    700
                )
                true
            }

            if (!cameraInitialized) {
                val target = when {
                    hasLocal -> LatLng(localLatitude!!, localLongitude!!)
                    hasRemote -> LatLng(remoteLatitude!!, remoteLongitude!!)
                    else -> null
                }

                if (target != null) {
                    currentMap.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(target, 19.0),
                        800
                    )
                    cameraInitialized = true
                }
            }

            // When the second phone first reports its position, frame both
            // phones instead of leaving the camera locked on the first marker.
            if (hasLocal && hasRemote && !remoteCameraAdjusted) {
                val separation = distanceBetweenMeters(
                    localLatitude!!, localLongitude!!,
                    remoteLatitude!!, remoteLongitude!!
                )
                val center = LatLng(
                    (localLatitude!! + remoteLatitude!!) / 2.0,
                    (localLongitude!! + remoteLongitude!!) / 2.0
                )
                val zoom = when {
                    separation > 20_000 -> 7.0
                    separation > 5_000 -> 9.0
                    separation > 1_000 -> 11.0
                    separation > 250 -> 13.0
                    separation > 50 -> 15.0
                    else -> 19.0
                }
                currentMap.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(center, zoom),
                    900
                )
                remoteCameraAdjusted = true
            }

            if (isTracking) {
                // During recovery, follow the lost phone's live marker first.
                // If no remote fix exists yet, keep the tracker phone in view.
                val followTarget = when {
                    hasRemote -> LatLng(remoteLatitude!!, remoteLongitude!!)
                    hasLocal -> LatLng(localLatitude!!, localLongitude!!)
                    else -> null
                }
                followTarget?.let { target ->
                    currentMap.animateCamera(
                        CameraUpdateFactory.newLatLng(target),
                        650
                    )
                }
            }
        }

        if (!isPreview && styleLoaded && !hasPhoneLocation) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .background(
                        searchCardColor.copy(alpha = 0.97f),
                        RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "⌖",
                    color = Color(0xFF3478F6),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "No phone locations yet",
                    color = searchTextColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Get this phone's location or connect another phone to see its location on the map.",
                    color = if (isDark) Color(0xFFADB9CA) else Color(0xFF64748B),
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }

        // FULL MAP UI: Hidden in Home preview

        if (!isPreview) {

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            searchCardColor,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                "Search shop, road or area",
                                fontSize = 13.sp
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = { performSearch() }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = searchTextColor,
                            unfocusedTextColor = searchTextColor,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            cursorColor = Color(0xFF287BFF)
                        )
                    )

                    TextButton(onClick = { performSearch() }) {
                        Text(
                            "Search",
                            color = Color(0xFF287BFF),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (searchLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                }

                searchError?.let { error ->
                    Text(
                        error,
                        color = Color(0xFFE57373),
                        fontSize = 12.sp,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .background(
                                searchCardColor,
                                RoundedCornerShape(8.dp)
                            )
                            .padding(10.dp)
                    )
                }

                if (searchResults.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .heightIn(max = 250.dp)
                            .background(
                                searchCardColor,
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        items(searchResults) { place ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val position = LatLng(
                                            place.latitude,
                                            place.longitude
                                        )

                                        map?.let { currentMap ->
                                            searchMarker?.let {
                                                currentMap.removeMarker(it)
                                            }

                                            searchMarker = currentMap.addMarker(
                                                MarkerOptions()
                                                    .position(position)
                                                    .title(place.name)
                                                    .snippet(place.address)
                                            )

                                            currentMap.animateCamera(
                                                CameraUpdateFactory.newLatLngZoom(
                                                    position,
                                                    17.0
                                                ),
                                                900
                                            )
                                        }

                                        selectedPlace = place.name
                                        selectedPlaceCoordinates = position
                                        routeSummary = null
                                        searchResults = emptyList()
                                        searchError = null
                                    }
                                    .padding(13.dp)
                            ) {
                                Text(
                                    place.name,
                                    color = searchTextColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )

                                if (place.address.isNotBlank()) {
                                    Text(
                                        place.address,
                                        color = if (isDark) {
                                            Color(0xFFADB9CA)
                                        } else {
                                            Color(0xFF64748B)
                                        },
                                        fontSize = 11.sp
                                    )
                                }
                            }

                            HorizontalDivider(
                                color = Color.Gray.copy(alpha = 0.2f)
                            )
                        }
                    }
                }
            }

            Text(
                text = when (locationHistory.lastOrNull()?.source) {
                    "LIVE" -> "● LIVE GPS FEED"
                    "RELAY" -> "● LAST SEEN VIA RELAY"
                    else -> if (isTracking) "● Location tracking active" else "Map preview"
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 76.dp)
                    .background(
                        Color.Black.copy(alpha = 0.75f),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )

            selectedPlace?.let { placeName ->
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 55.dp, start = 12.dp, end = 12.dp)
                        .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Destination: $placeName", color = Color.White, fontSize = 12.sp)
                    routeSummary?.let { Text(it, color = Color.White, fontSize = 11.sp) }
                    Button(
                        onClick = { requestDestinationRoute() },
                        enabled = !routeLoading && localLatitude != null && selectedPlaceCoordinates != null
                    ) {
                        Text(if (routeLoading) "Calculating route…" else "Start riding route")
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MapControlButton(if (is3DMode) "2D" else "3D", "Toggle real 3D building view", isDark) {
                    is3DMode = !is3DMode
                    map?.let { currentMap ->
                        currentMap.style?.getLayer("phonefinder-buildings-3d")?.setProperties(
                            PropertyFactory.visibility(
                                if (is3DMode) Property.VISIBLE else Property.NONE
                            )
                        )
                        val camera = currentMap.cameraPosition
                        camera.target?.let { target ->
                            currentMap.animateCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(target)
                                        .zoom(maxOf(camera.zoom, 15.5))
                                        .bearing(camera.bearing)
                                        .tilt(if (is3DMode) 58.0 else 0.0)
                                        .build()
                                ),
                                650
                            )
                        }
                    }
                }

                MapControlButton(if (isSatelliteMode) "MAP" else "SAT", "Switch street and satellite map", isDark) {
                    val currentMap = map
                    val satelliteLayer = currentMap?.style?.getLayer("phonefinder-satellite-layer")
                    if (satelliteLayer != null) {
                        isSatelliteMode = !isSatelliteMode
                        satelliteLayer.setProperties(
                            PropertyFactory.visibility(
                                if (isSatelliteMode) Property.VISIBLE else Property.NONE
                            )
                        )
                    } else {
                        Log.w("PhoneFinderMap", "Satellite layer unavailable; check MapTiler API key")
                    }
                }

                MapControlButton("◎", "Center on my phone", isDark) {
                    if (localLatitude != null && localLongitude != null) {
                        map?.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(localLatitude, localLongitude),
                                17.0
                            ),
                            700
                        )
                    }
                }

                MapControlButton("+", "Zoom in", isDark) {
                    map?.animateCamera(
                        CameraUpdateFactory.zoomIn(),
                        250
                    )
                }

                MapControlButton("−", "Zoom out", isDark) {
                    map?.animateCamera(
                        CameraUpdateFactory.zoomOut(),
                        250
                    )
                }

                MapControlButton("N", "Reset map direction to north", isDark) {
                    map?.animateCamera(
                        CameraUpdateFactory.bearingTo(0.0),
                        400
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .background(
                        Color.Black.copy(alpha = 0.78f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "● My Phone",
                    color = Color(0xFF80BFFF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "● Lost Phone",
                    color = Color(0xFF80E0A0),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "● Live GPS only",
                    color = Color(0xFF80BFFF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (!styleLoaded) {
            Text(
                "Loading map...",
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(
                        Color.Black.copy(alpha = 0.75f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(14.dp),
                color = Color.White,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun MapControlButton(
    label: String,
    description: String,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val buttonColor = if (isDark) Color(0xFF182438) else Color.White
    val contentColor = if (isDark) Color(0xFFF3F6FC) else Color(0xFF17212B)
    val outlineColor = if (isDark) Color(0xFF33445E) else Color(0xFFE4EAF2)
    Surface(
        modifier = Modifier
            .size(46.dp)
            .semantics { contentDescription = description }
            .clickable { onClick() },
        shape = RoundedCornerShape(15.dp),
        color = buttonColor,
        border = androidx.compose.foundation.BorderStroke(1.dp, outlineColor),
        shadowElevation = 5.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = contentColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}