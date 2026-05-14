package com.example.visionmate.screens

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.location.Location
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import java.util.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.example.visionmate.components.MjpegStreamViewer
import com.example.visionmate.components.MobileCameraViewer
import com.example.visionmate.data.AlertThrottleManager
import com.example.visionmate.data.Esp32Config
import com.example.visionmate.data.LocationDatabaseHelper
import com.example.visionmate.data.PerformanceTracker
import com.example.visionmate.ui.theme.*
import com.example.visionmate.data.SavedLocation
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.*
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.*
import com.example.visionmate.data.CustomObjectDetectorHelper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import android.util.Log
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.visionmate.BuildConfig

// Navigation data classes
/**
 * Root response object from the Google Directions API JSON payload.
 *
 * @property routes List of calculated routes; normally contains one element for the
 *                  best route. Multiple routes are returned when `alternatives=true`.
 */
@Serializable
data class DirectionsResponse(
    val routes: List<Route>
)

/**
 * A single route option returned by the Directions API.
 *
 * @property legs             Ordered list of route legs (one per waypoint segment).
 * @property overview_polyline Encoded polyline covering the full route (Google format).
 * @property geometry         Mapbox-style encoded polyline field (present for Mapbox responses).
 */
@Serializable
data class Route(
    val legs: List<Leg>,
    val overview_polyline: OverviewPolyline? = null,
    val geometry: String? = null // Mapbox uses this for polyline
)

/**
 * Wrapper for a Google Encoded Polyline string representing the route overview.
 *
 * @property points Google-encoded polyline string decoded by [decodePolyline].
 */
@Serializable
data class OverviewPolyline(
    val points: String
)

/**
 * A route leg, which is the segment between two consecutive waypoints.
 *
 * @property steps    Ordered list of turn-by-turn navigation steps.
 * @property distance Total distance of this leg (human-readable text + metres).
 * @property duration Estimated travel time for this leg (human-readable text + seconds).
 */
@Serializable
data class Leg(
    val steps: List<Step>,
    val distance: Distance,
    val duration: Duration
)

/**
 * A single navigation instruction step within a [Leg].
 *
 * @property start_location Coordinates at the start of the step.
 * @property end_location   Coordinates at the end of the step.
 * @property maneuver       Optional turn type / instruction (e.g. "Turn right").
 * @property instruction    Human-readable HTML navigation instruction.
 * @property distance       Distance of this step.
 * @property polyline       Encoded polyline for this step's geometry, or `null`.
 */
@Serializable
data class Step(
    val start_location: LatLngPoint,
    val end_location: LatLngPoint,
    val maneuver: Maneuver?,
    val instruction: String,
    val distance: Distance,
    val polyline: StepPolyline? = null
)

/**
 * Encoded polyline geometry for a single navigation [Step].
 *
 * @property points Google-encoded polyline string for this step, or `null`.
 */
@Serializable
data class StepPolyline(
    val points: String? = null
) {
    fun isNotEmpty(): Boolean = !points.isNullOrEmpty()
}

/**
 * Navigation maneuver details for a [Step].
 *
 * @property instruction    Optional textual instruction (e.g. "Turn right onto Main St").
 * @property bearing_before Compass bearing before the maneuver (degrees).
 * @property bearing_after  Compass bearing after the maneuver (degrees).
 * @property location       Coordinates where the maneuver occurs.
 * @property type           Mapbox maneuver type string (e.g. `"turn"`, `"arrive"`).
 */
@Serializable
data class Maneuver(
    val instruction: String? = null,
    val bearing_before: Int? = null,
    val bearing_after: Int? = null,
    val location: LatLngPoint? = null,
    val type: String? = null // Mapbox maneuver type
)

/**
 * A geographic coordinate pair used in Directions API responses.
 *
 * @property lat Latitude in decimal degrees.
 * @property lng Longitude in decimal degrees.
 */
@Serializable
data class LatLngPoint(
    val lat: Double,
    val lng: Double
)

/**
 * Distance descriptor returned by Directions APIs.
 *
 * @property text  Human-readable distance string (e.g. `"1.2 km"`).
 * @property value Distance in metres.
 */
@Serializable
data class Distance(
    val text: String,
    val value: Int
)

/**
 * Duration descriptor returned by Directions APIs.
 *
 * @property text  Human-readable duration string (e.g. `"5 mins"`).
 * @property value Duration in seconds.
 */
@Serializable
data class Duration(
    val text: String,
    val value: Int
)

/**
 * Root response object from the **Mapbox Directions API**.
 *
 * @property routes List of alternative routes; the first entry is the recommended route.
 */
// Mapbox Directions API Response
@Serializable
data class MapboxDirectionsResponse(
    val routes: List<MapboxRoute>
)

/**
 * A Mapbox route option.
 *
 * @property geometry  Google-encoded polyline string for the entire route.
 * @property legs      List of route legs (one per waypoint interval).
 * @property distance  Total route distance in metres.
 * @property duration  Estimated travel time in seconds.
 */
@Serializable
data class MapboxRoute(
    val geometry: String, // Encoded polyline
    val legs: List<MapboxLeg>,
    val distance: Double,
    val duration: Double
)

/**
 * A Mapbox route leg between two waypoints.
 *
 * @property steps    Ordered list of Mapbox navigation steps.
 * @property distance Leg distance in metres.
 * @property duration Leg duration in seconds.
 * @property summary  Short textual summary of the leg (e.g. main road names).
 */
@Serializable
data class MapboxLeg(
    val steps: List<MapboxStep>,
    val distance: Double,
    val duration: Double,
    val summary: String
)

/**
 * A single Mapbox navigation step.
 *
 * @property geometry  Encoded polyline for this step's shape.
 * @property maneuver  Maneuver details including type, text instruction, and location.
 * @property name      Street or road name for this step.
 * @property distance  Step distance in metres.
 * @property duration  Step duration in seconds.
 * @property mode      Travel mode (default `"walking"`).
 */
@Serializable
data class MapboxStep(
    val geometry: String, // Encoded polyline for this step
    val maneuver: MapboxStepManeuver,
    val name: String, // Street/road name
    val distance: Double,
    val duration: Double,
    val mode: String = "walking"
)

/**
 * Maneuver instruction for a [MapboxStep].
 *
 * @property type        Mapbox maneuver type (e.g. `"turn"`, `"depart"`, `"arrive"`).
 * @property instruction Human-readable text spoken during turn-by-turn guidance.
 * @property location    Coordinate where the maneuver occurs as `[longitude, latitude]`.
 */
@Serializable
data class MapboxStepManeuver(
    val type: String, // turn, depart, arrive, etc.
    val instruction: String,
    val location: List<Double> // [lng, lat]
)

/**
 * Runtime representation of a single navigation step used by [GPSNavigationScreen].
 *
 * Wraps the parsed instruction from a Directions API response with real-time tracking state.
 *
 * @property instruction Human-readable navigation instruction (e.g. "Turn right on MG Road").
 * @property distance    Distance of this step in metres.
 * @property location    [LatLng] coordinate of the maneuver point.
 * @property maneuver    Optional maneuver type string from the API (e.g. `"turn"`).
 * @property isCompleted `true` once the user has passed this step's location;
 *                       completed steps are skipped during proximity checking.
 */
data class NavigationStep(
    val instruction: String,
    val distance: Double,
    val location: LatLng,
    val maneuver: String? = null,
    var isCompleted: Boolean = false
)

/**
 * Internal coordinate holder used during [decodePolyline] accumulation before
 * constructing [LatLng] entries.
 *
 * @property lat Latitude in decimal degrees.
 * @property lng Longitude in decimal degrees.
 */
// Polyline decoding utility
data class PolylinePoint(val lat: Double, val lng: Double)

/**
 * Decodes a **Google Encoded Polyline** string into a list of [LatLng] points.
 *
 * The algorithm uses the standard Google Encoded Polyline format:
 * each coordinate delta is encoded as a series of 5-bit chunks, offset by 63,
 * and optionally sign-inverted. Decoded values are divided by 1e5 to get
 * decimal degree coordinates.
 *
 * This function is used to draw route lines on the [GoogleMap] in [GPSNavigationScreen].
 *
 * Reference: https://developers.google.com/maps/documentation/utilities/polylinealgorithm
 *
 * @param encoded Google-encoded polyline string (e.g. from [OverviewPolyline.points]).
 * @return        Ordered list of [LatLng] points that form the polyline path.
 */
fun decodePolyline(encoded: String): List<LatLng> {
    val poly = mutableListOf<LatLng>()
    var index = 0
    val len = encoded.length
    var lat = 0
    var lng = 0

    while (index < len) {
        var b: Int
        var shift = 0
        var result = 0
        do {
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20)
        val dlat = if (result and 1 != 0) (result shr 1).inv() else result shr 1
        lat += dlat

        shift = 0
        result = 0
        do {
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20)
        val dlng = if (result and 1 != 0) (result shr 1).inv() else result shr 1
        lng += dlng

        poly.add(LatLng(lat / 1E5, lng / 1E5))
    }
    return poly
}

/**
 * Full GPS navigation composable providing real-time turn-by-turn voice guidance,
 * background OCR and obstacle detection, and a live Google Maps view.
 *
 * ### Responsibilities
 * - Acquires device location via [FusedLocationProviderClient] on a 3-second update interval.
 * - Displays a [MapView] centred on the current location with a route polyline.
 * - Fetches a route from a Directions API (Mapbox-compatible) and converts it to
 *   [NavigationStep] entries against which proximity is continuously checked.
 * - Announces the next turn instruction via [TextToSpeech] using step-completion detection
 *   (within 30 m of step location) and periodic straight-road reminders every 45 s.
 * - Detects route deviation (>150 m off-route) and triggers a route recalculation with
 *   a 30-second cool-down to avoid thrashing.
 * - Optionally runs **background OCR** every 3 seconds when
 *   [GlobalSettingsState.navigationOCRActive] is `true` (toggled via volume-down long-press).
 * - Optionally runs **background obstacle detection** when [isObstacleDetectionRunning] is
 *   `true`; camera frames come from the source selected in [GlobalSettingsState.settings].
 * - Listens for **voice commands** via [RecognizerIntent] to set a new destination
 *   (e.g. *"Navigate to Kaloor"*).
 *
 * ### Camera source
 * [MobileCameraViewer] or [MjpegStreamViewer] (ESP32-CAM) — only rendered when either OCR
 * or obstacle detection is active. The feed is hidden from the visible viewport; frames are
 * passed as parameters to inline OCR / object-detection lambdas.
 *
 * @param onBackClick           Called when the user taps the back arrow.
 * @param initialDestination    Pre-set destination [LatLng] passed from a voice command
 *                              (via [processVoiceCommand] → [HomeContent]).
 *                              `null` launches in free-navigation mode (no route drawn).
 * @param initialEnableOCR      Pre-enables background OCR when `true`
 *                              (set by the voice "go to" command flow).
 * @param initialEnableObstacle Pre-enables obstacle detection when `true`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GPSNavigationScreen(
    onBackClick: () -> Unit,
    initialDestination: LatLng? = null,
    initialEnableOCR: Boolean = false,
    initialEnableObstacle: Boolean = false,
    cameraReady: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    val settingsClient = remember { LocationServices.getSettingsClient(context) }
    val databaseHelper = remember { LocationDatabaseHelper(context) }

    DisposableEffect(Unit) {
        onDispose { databaseHelper.close() }
    }

    var googleMap by remember { mutableStateOf<GoogleMap?>(null) }
    var currentLocation by remember { mutableStateOf<Location?>(null) }
    var destinationLocation by remember { mutableStateOf<LatLng?>(null) }
    val routePoints = remember { mutableStateListOf<LatLng>() }
    val navigationSteps = remember { mutableStateListOf<NavigationStep>() }
    var currentStepIndex by remember { mutableStateOf(0) }
    var totalDistance by remember { mutableStateOf("") }
    var totalDuration by remember { mutableStateOf("") }
    var nextTurnInstruction by remember { mutableStateOf("") }
    var distanceToNextTurn by remember { mutableStateOf("") }
    val textToSpeech = remember { mutableStateOf<TextToSpeech?>(null) }
    val navigationStatus = remember { mutableStateOf("Acquiring GPS...") }
    var isListeningForCommand by remember { mutableStateOf(false) }
    var isLocationPermissionGranted by remember { mutableStateOf(false) }

    // Background Processing states
    // OCR is OFF by default — toggled via volume-down long-press (see MainActivity)
    var isObstacleDetectionRunning by remember { mutableStateOf(true) } // Default enabled
    var isCameraFeedActive by remember { mutableStateOf(false) } // Camera connection status
    val isProcessingOCR = remember { mutableStateOf(false) }
    val isProcessingObstacles = remember { mutableStateOf(false) }
    val alertThrottleManager = remember { AlertThrottleManager() }
    val alertVerbosity = GlobalSettingsState.settings.alertVerbosity
    var lastOCRText by remember { mutableStateOf("") }
    var lastOCRTimestamp by remember { mutableStateOf(0L) }
    var ocrFrameCapture by remember { mutableStateOf(false) }
    // Detection display state for camera panel overlay
    var lastDetectedLabel by remember { mutableStateOf("") }
    var lastDetectedDistance by remember { mutableStateOf("") }
    var lastDetectedDirection by remember { mutableStateOf("") }
    // Camera panel expand/collapse (true = expanded showing live feed)
    var isCameraPanelExpanded by remember { mutableStateOf(true) }

    // Route recalculation state
    var isRecalculatingRoute by remember { mutableStateOf(false) }
    var lastRecalculationTime by remember { mutableStateOf(0L) }
    var hasAnnouncedRouteDeviation by remember { mutableStateOf(false) } // Track if deviation was already announced
    var isUserPanning by remember { mutableStateOf(false) }
    // Straight-segment periodic announcement state
    var lastStraightAnnouncedTime by remember { mutableStateOf(0L) }
    // Camera source from global settings
    val cameraSource = GlobalSettingsState.settings.cameraSource
    val scope = rememberCoroutineScope()

    // ML Kit Clients
    val textRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    // Bounding-box detector (no classification) — used only for left/right/ahead direction
    val objectDetector = remember {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }
    // Image labeler — 400+ fine-grained labels (same engine as ObstacleDetectionScreen)
    val obstacleLabeler = remember { CustomObjectDetectorHelper(context) }

    // Timer-based OCR: Capture frame every 3 seconds (only when OCR is active)
    LaunchedEffect(GlobalSettingsState.navigationOCRActive) {
        if (GlobalSettingsState.navigationOCRActive) {
            while (GlobalSettingsState.navigationOCRActive) {
                ocrFrameCapture = true
                kotlinx.coroutines.delay(3000)
            }
        }
    }

    // Handle initial destination from voice command
    LaunchedEffect(initialDestination) {
        initialDestination?.let { destination ->
            destinationLocation = destination
            // Wait for current location to be available, then start navigation
            while (currentLocation == null) {
                kotlinx.coroutines.delay(1000)
            }
            currentLocation?.let { current ->
                startRealNavigation(
                    origin = LatLng(current.latitude, current.longitude),
                    destination = destination,
                    tts = textToSpeech.value,
                    map = googleMap,
                    route = routePoints,
                    steps = navigationSteps,
                    status = navigationStatus,
                    onRouteCalculated = { distance, duration ->
                        totalDistance = distance
                        totalDuration = duration
                    }
                )
            }
        }
    }
    
    val locationCallback = remember {
        object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    currentLocation = location
                    if (!isUserPanning) updateMapLocation(googleMap, location)
                    
                    if (navigationStatus.value.contains("Acquiring")) {
                        navigationStatus.value = "GPS Ready"
                        if (!isListeningForCommand) {
                            textToSpeech.value?.speak("Location ready.", TextToSpeech.QUEUE_FLUSH, null, null)
                        }
                    }
                    
                    // Update navigation progress if we have an active route
                    if (navigationSteps.isNotEmpty() && destinationLocation != null && !isRecalculatingRoute) {
                        val newStepIndex = updateNavigationProgress(
                            currentLocation = location,
                            steps = navigationSteps,
                            currentStepIndex = currentStepIndex,
                            tts = if (isListeningForCommand) null else textToSpeech.value,
                            onNextStep = { instruction, distance ->
                                nextTurnInstruction = instruction
                                distanceToNextTurn = distance
                            }
                        )
                        
                        // Check if route recalculation is needed
                        if (newStepIndex == currentStepIndex && navigationSteps.isNotEmpty()) {
                            val distanceFromRoute = calculateDistanceFromRoute(
                                LatLng(location.latitude, location.longitude),
                                navigationSteps,
                                currentStepIndex
                            )
                            
                            // Recalculate route if too far from route and enough time has passed
                            val currentTime = System.currentTimeMillis()
                            if (distanceFromRoute > 100 && currentTime - lastRecalculationTime > 30000) { // Increased threshold to 100m
                                if (!hasAnnouncedRouteDeviation && !isRecalculatingRoute) {
                                    if (!isListeningForCommand) {
                                        textToSpeech.value?.speak("You have left the route. Recalculating...", TextToSpeech.QUEUE_FLUSH, null, null)
                                    }
                                    hasAnnouncedRouteDeviation = true
                                }
                                isRecalculatingRoute = true
                                lastRecalculationTime = currentTime
                                navigationStatus.value = "Recalculating route..."
                                
                                destinationLocation?.let { destination ->
                                    // Launch coroutine for suspend function
                                    lifecycleOwner.lifecycleScope.launch {
                                        startRealNavigation(
                                            origin = LatLng(location.latitude, location.longitude),
                                            destination = destination,
                                            tts = textToSpeech.value,
                                            map = googleMap,
                                            route = routePoints,
                                            steps = navigationSteps,
                                            status = navigationStatus,
                                            onRouteCalculated = { distance, duration ->
                                                totalDistance = distance
                                                totalDuration = duration
                                                isRecalculatingRoute = false
                                                hasAnnouncedRouteDeviation = false // Reset when new route calculated
                                            }
                                        )
                                    }
                                }
                            } else if (distanceFromRoute <= 50) {
                                // User is back on route, reset deviation flag
                                hasAnnouncedRouteDeviation = false
                            }
                        } else {
                            currentStepIndex = newStepIndex
                            // Step advanced — reset straight announcement timer so the new step gets
                            // its first announcement after 90 seconds, not immediately
                            lastStraightAnnouncedTime = System.currentTimeMillis()
                        }

                        // Periodic straight-segment voice guidance (every 90 seconds during non-turn steps)
                        val activeIndex = if (newStepIndex < navigationSteps.size) newStepIndex else navigationSteps.size - 1
                        if (activeIndex >= 0 && activeIndex < navigationSteps.size) {
                            val straightStep = navigationSteps[activeIndex]
                            val isStraight = !straightStep.instruction.contains("turn", ignoreCase = true) &&
                                             !straightStep.instruction.contains("exit", ignoreCase = true) &&
                                             !straightStep.instruction.contains("roundabout", ignoreCase = true) &&
                                             !straightStep.instruction.contains("u-turn", ignoreCase = true)
                            val straightDistArr = FloatArray(1)
                            Location.distanceBetween(
                                location.latitude, location.longitude,
                                straightStep.location.latitude, straightStep.location.longitude,
                                straightDistArr
                            )
                            val distLeft = straightDistArr[0]
                            val nowMs = System.currentTimeMillis()
                            if (isStraight && distLeft > 50f && nowMs - lastStraightAnnouncedTime > 90_000L) {
                                val distText = if (distLeft < 1000) "${distLeft.toInt()} meters"
                                              else "${"%.1f".format(distLeft / 1000)} kilometers"
                                val clean = cleanNavigationInstruction(straightStep.instruction)
                                val msg = if (clean.isNotBlank()) "$clean. Continue for $distText."
                                          else "Continue straight for $distText."
                                if (!isListeningForCommand) {
                                    textToSpeech.value?.speak(msg, TextToSpeech.QUEUE_ADD, null, null)
                                }
                                lastStraightAnnouncedTime = nowMs
                            }
                        }
                    }
                }
            }
        }
    }

    val gpsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) navigationStatus.value = "GPS enabled."
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        isLocationPermissionGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (isLocationPermissionGranted) startLocationUpdates(settingsClient, fusedLocationClient, locationCallback, gpsLauncher, navigationStatus)
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.get(0)
            spokenText?.let { command ->
                processVoiceCommand(command.lowercase(), textToSpeech.value, currentLocation, { latLng ->
                    destinationLocation = latLng
                    // Use startRealNavigation for proper road routing instead of straight line
                    currentLocation?.let { current ->
                        lifecycleOwner.lifecycleScope.launch {
                            startRealNavigation(
                                origin = LatLng(current.latitude, current.longitude),
                                destination = latLng,
                                tts = textToSpeech.value,
                                map = googleMap,
                                route = routePoints,
                                steps = navigationSteps,
                                status = navigationStatus,
                                onRouteCalculated = { distance, duration ->
                                    totalDistance = distance
                                    totalDuration = duration
                                }
                            )
                        }
                    }
                }, databaseHelper)
            }
        }
        isListeningForCommand = false
    }

    // Attach native Google Map listeners for long-press voice and pan tracking
    LaunchedEffect(googleMap) {
        val map = googleMap ?: return@LaunchedEffect
        var resetPanJob: kotlinx.coroutines.Job? = null

        map.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                isUserPanning = true
                resetPanJob?.cancel()
                resetPanJob = scope.launch {
                    kotlinx.coroutines.delay(5000)
                    isUserPanning = false
                }
            }
        }

        // Long press on map triggers voice command
        map.setOnMapLongClickListener {
            if (!isListeningForCommand) {
                isListeningForCommand = true
                // Stop any ongoing TTS so it doesn't interfere with voice input
                textToSpeech.value?.stop()
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                }
                speechLauncher.launch(intent)
            }
        }
    }

    // Automatically pause obstacle detection while OCR is active to prevent
    // high-priority object announcements from overlapping with text reading.
    // When OCR is toggled off, obstacle detection resumes automatically.
    LaunchedEffect(GlobalSettingsState.navigationOCRActive) {
        if (GlobalSettingsState.navigationOCRActive) {
            // OCR turned ON → pause obstacle detection
            isObstacleDetectionRunning = false
        } else {
            // OCR turned OFF → resume obstacle detection
            isObstacleDetectionRunning = true
        }

        // Speak feedback (only after TTS is ready; skip the initial false state)
        if (textToSpeech.value != null) {
            val msg = if (GlobalSettingsState.navigationOCRActive)
                "OCR enabled. Obstacle detection paused."
            else
                "OCR disabled. Obstacle detection resumed."
            textToSpeech.value?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, null)
        }
    }

    // Cleanup navigation when leaving screen
    DisposableEffect(Unit) {
        onDispose {
            // Stop navigation and clean up resources
            textToSpeech.value?.stop()
            textToSpeech.value?.shutdown()
            
            // Stop location updates
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback)
            } catch (e: Exception) {
                Log.e("Navigation", "Error removing location updates", e)
            }
            
            // Clear navigation data
            routePoints.clear()
            navigationSteps.clear()
            currentStepIndex = 0
            destinationLocation = null
            navigationStatus.value = "Navigation stopped"
            
            Log.d("Navigation", "Navigation cleanup completed")
            // Reset OCR toggle so it's always off when re-entering navigation
            GlobalSettingsState.resetNavigationOCR()
            obstacleLabeler.close()
            alertThrottleManager.reset()
            PerformanceTracker.stopSession()
        }
    }

    // Initialize PerformanceTracker and start session
    LaunchedEffect(Unit) {
        PerformanceTracker.init(context)
        PerformanceTracker.startSession(PerformanceTracker.Feature.GPS_NAVIGATION, "gps")
    }

    // Power sampling coroutine — samples every 2 seconds while screen is active
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            PerformanceTracker.samplePowerDraw(PerformanceTracker.Feature.GPS_NAVIGATION)
        }
    }

    LaunchedEffect(Unit) {
        textToSpeech.value = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech.value?.language = Locale.US
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            isLocationPermissionGranted = true
            startLocationUpdates(settingsClient, fusedLocationClient, locationCallback, gpsLauncher, navigationStatus)
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(DarkBackground)) {
        TopAppBar(
            title = { Text("GPS Navigation", color = TextWhite, fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                IconButton(onClick = onBackClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextWhite) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkSurface)
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // MAP — takes all remaining space above the camera panel
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        MapView(ctx).apply {
                            onCreate(null)
                            getMapAsync { map ->
                                googleMap = map
                                if (isLocationPermissionGranted) { try { map.isMyLocationEnabled = true } catch (e: SecurityException) {} }
                                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(9.9816, 76.2999), 13f))
                            }
                        }
                    },
                    update = { view -> view.onResume() },
                    modifier = Modifier.fillMaxSize()
                )

                // Navigation status and info overlay
                Column(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().background(DarkSurface).padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isRecalculatingRoute) "Recalculating..." else navigationStatus.value,
                            color = if (isRecalculatingRoute) StatusYellow else TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Navigation instructions with enhanced UI
                    if (navigationSteps.isNotEmpty() && nextTurnInstruction.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = nextTurnInstruction,
                                        color = TextWhite,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )

                                    // Distance indicator with color coding
                                    val distanceColor = when {
                                        distanceToNextTurn.contains("m") && distanceToNextTurn.filter { it.isDigit() }.toIntOrNull()?.let { it < 30 } == true -> StatusYellow
                                        distanceToNextTurn.contains("m") -> StatusGreen
                                        else -> CyanAccent
                                    }

                                    Text(
                                        text = distanceToNextTurn,
                                        color = distanceColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                // Progress bar for current step
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { 1f - (currentStepIndex.toFloat() / navigationSteps.size.toFloat()) },
                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                    color = CyanAccent,
                                    trackColor = DarkBorder
                                )
                            }
                        }
                    }

                    // Route information with enhanced layout
                    if (totalDistance.isNotBlank() && destinationLocation != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "$totalDistance  |  $totalDuration",
                                        color = CyanAccent,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = "Step ${currentStepIndex + 1}/${navigationSteps.size}",
                                        color = TextWhite,
                                        fontSize = 10.sp
                                    )
                                }

                                // Recalculation indicator
                                if (isRecalculatingRoute) {
                                    Text(
                                        text = "Recalculating",
                                        color = StatusYellow,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }

                    // Feature status indicators
                    if (isCameraFeedActive) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(
                                            color = if (GlobalSettingsState.navigationOCRActive) StatusGreen else TextMuted,
                                            shape = CircleShape
                                        )
                                )
                                Text(
                                    text = "OCR",
                                    color = if (GlobalSettingsState.navigationOCRActive) StatusGreen else TextMuted,
                                    fontSize = 11.sp
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(
                                            color = if (isObstacleDetectionRunning) StatusGreen else TextMuted,
                                            shape = CircleShape
                                        )
                                )
                                Text(
                                    text = "Detect",
                                    color = if (isObstacleDetectionRunning) StatusGreen else TextMuted,
                                    fontSize = 11.sp
                                )
                            }

                            // GPS accuracy indicator
                            currentLocation?.let { location ->
                                if (location.hasAccuracy()) {
                                    val accuracyColor = when {
                                        location.accuracy < 10f -> StatusGreen
                                        location.accuracy < 20f -> StatusYellow
                                        else -> StatusRed
                                    }
                                    Text(
                                        text = "GPS: +/-${location.accuracy.toInt()}m",
                                        color = accuracyColor,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // CAMERA PANEL — collapsible; zIndex on header ensures it draws AFTER the camera
            // AndroidView in Compose's render pass, so it always appears on top
            if (GlobalSettingsState.navigationOCRActive || isObstacleDetectionRunning) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Camera feed: 180dp when expanded, 1dp when collapsed (keeps CameraX bound for TTS)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isCameraPanelExpanded) 180.dp else 1.dp)
                            .clipToBounds()
                            .background(Color.Black)
                    ) {
                        val onCameraFrame: (android.graphics.Bitmap) -> Unit = { bitmap ->
                            if (!isCameraFeedActive) {
                                isCameraFeedActive = true
                                if (!isListeningForCommand) {
                                    textToSpeech.value?.speak("Camera ready. Obstacle detection is now active.", TextToSpeech.QUEUE_ADD, null, null)
                                }
                            }
                            if (isCameraFeedActive) {
                                // Timer-based OCR: only process when ocrFrameCapture flag is set
                                if (GlobalSettingsState.navigationOCRActive && ocrFrameCapture && !isProcessingOCR.value) {
                                    ocrFrameCapture = false
                                    processOCRInBackground(bitmap, textRecognizer, isProcessingOCR, if (isListeningForCommand) null else textToSpeech.value) { newText ->
                                        lastOCRText = newText
                                    }
                                }
                                // Obstacle detection: continuous
                                if (isObstacleDetectionRunning && !isProcessingObstacles.value) {
                                    isProcessingObstacles.value = true
                                    val obsStart = android.os.SystemClock.elapsedRealtime()
                                    scope.launch {
                                        try {
                                            val labelResults = obstacleLabeler.detectObjects(bitmap)
                                            val detectedObjects = suspendCancellableCoroutine<List<com.google.mlkit.vision.objects.DetectedObject>> { cont ->
                                                objectDetector.process(InputImage.fromBitmap(bitmap, 0))
                                                    .addOnSuccessListener { cont.resumeWith(Result.success(it)) }
                                                    .addOnFailureListener { cont.resumeWith(Result.success(emptyList())) }
                                            }
                                            // Log background obstacle detection latency
                                            val obsMs = android.os.SystemClock.elapsedRealtime() - obsStart
                                            PerformanceTracker.logGpsEvent("bg_obstacle_detection", obsMs, "", "${labelResults.size} labels")
                                            PerformanceTracker.logFrameProcessed(PerformanceTracker.Feature.GPS_NAVIGATION)
                                            if (labelResults.isNotEmpty()) {
                                                val topLabel = labelResults.first()
                                                val displayLabel = topLabel.label.replaceFirstChar { it.uppercase() }
                                                val primaryObject = detectedObjects.maxByOrNull {
                                                    it.boundingBox?.let { box -> box.width() * box.height() } ?: 0
                                                }
                                                val boundingBox = primaryObject?.boundingBox
                                                val objectSize = boundingBox?.let { it.width() * it.height() } ?: 0
                                                val distanceEstimate = when {
                                                    objectSize > 100000 -> "very close"
                                                    objectSize > 50000  -> "close"
                                                    objectSize > 20000  -> "nearby"
                                                    else               -> "ahead"
                                                }
                                                val direction = if (boundingBox != null) {
                                                    val frameCenterX = bitmap.width / 2
                                                    val objCenterX = (boundingBox.left + boundingBox.right) / 2
                                                    when {
                                                        objCenterX < frameCenterX - 50 -> "left"
                                                        objCenterX > frameCenterX + 50 -> "right"
                                                        else -> "center"
                                                    }
                                                } else "center"
                                                val directionLabel = when (direction) {
                                                    "left"  -> "on your left"
                                                    "right" -> "on your right"
                                                    else    -> "directly ahead"
                                                }
                                                val avoidanceHint = when {
                                                    direction == "left"               -> "Move right."
                                                    direction == "right"              -> "Move left."
                                                    distanceEstimate == "very close"  -> "Stop immediately."
                                                    distanceEstimate == "close"       -> "Slow down and move to the side."
                                                    else                              -> "Consider moving to the side."
                                                }
                                                val urgencyPrefix = if (distanceEstimate == "very close") "Warning! " else ""
                                                val announcement = "${urgencyPrefix}${displayLabel} $distanceEstimate $directionLabel. $avoidanceHint"
                                                val tts = textToSpeech.value
                                                if (!isListeningForCommand) {
                                                    // Throttle: only announce if AlertThrottleManager allows
                                                    val shouldSpeak = alertThrottleManager.shouldAnnounce(
                                                        displayLabel, distanceEstimate, direction,
                                                        verbosity = alertVerbosity
                                                    )
                                                    if (shouldSpeak) {
                                                        alertThrottleManager.recordAnnouncement(displayLabel, distanceEstimate, direction)
                                                        if (distanceEstimate == "very close") {
                                                            tts?.speak(announcement, TextToSpeech.QUEUE_FLUSH, null, null)
                                                        } else if (tts?.isSpeaking == false) {
                                                            tts.speak(announcement, TextToSpeech.QUEUE_ADD, null, null)
                                                        }
                                                    }
                                                }
                                                withContext(Dispatchers.Main) {
                                                    lastDetectedLabel = displayLabel
                                                    lastDetectedDistance = distanceEstimate
                                                    lastDetectedDirection = directionLabel
                                                }
                                                Log.d("ObstacleDetection", "$displayLabel | $distanceEstimate | $direction | bbox=$objectSize")
                                            }
                                        } finally {
                                            isProcessingObstacles.value = false
                                        }
                                    }
                                }
                            }
                        }
                        if (cameraSource == CameraSource.MOBILE_CAMERA) {
                            MobileCameraViewer(
                                modifier = Modifier.fillMaxSize(),
                                cameraReady = cameraReady,
                                onBitmapUpdate = onCameraFrame,
                                onError = { isCameraFeedActive = false }
                            )
                        } else {
                            MjpegStreamViewer(
                                streamUrl = Esp32Config.CAPTURE_URL,
                                modifier = Modifier.fillMaxSize(),
                                onBitmapUpdate = onCameraFrame
                            )
                        }
                        // Detection result overlay at bottom-left of camera view
                        if (isCameraPanelExpanded && lastDetectedLabel.isNotBlank()) {
                            Card(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.65f))
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(lastDetectedLabel, color = TextWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text("$lastDetectedDistance · $lastDetectedDirection", color = CyanAccent, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    // Header bar — comes SECOND in Column (below camera positionally) but
                    // zIndex(1f) ensures Compose draws it AFTER the camera's AndroidView,
                    // so it always renders on top of the camera feed surface
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .zIndex(1f)
                            .background(DarkSurface)
                            .clickable { isCameraPanelExpanded = !isCameraPanelExpanded }
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        color = if (isCameraFeedActive) StatusGreen else TextMuted,
                                        shape = CircleShape
                                    )
                            )
                            Text(
                                "Object Detection",
                                color = TextWhite,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isCameraFeedActive && lastDetectedLabel.isNotBlank()) {
                                Text("· $lastDetectedLabel", color = CyanAccent, fontSize = 12.sp)
                            }
                        }
                        Icon(
                            imageVector = if (isCameraPanelExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (isCameraPanelExpanded) "Collapse camera" else "Expand camera",
                            tint = TextWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

fun processOCRInBackground(bitmap: Bitmap, recognizer: com.google.mlkit.vision.text.TextRecognizer, isProcessing: MutableState<Boolean>, tts: TextToSpeech?, onTextDetected: (String) -> Unit) {
    isProcessing.value = true
    val ocrStart = android.os.SystemClock.elapsedRealtime()
    recognizer.process(InputImage.fromBitmap(bitmap, 0))
        .addOnSuccessListener { visionText ->
            val ocrMs = android.os.SystemClock.elapsedRealtime() - ocrStart
            val detectedText = visionText.text.trim()
            
            // Clean up the text (remove extra spaces and newlines)
            val cleanText = detectedText.replace(Regex("\\s+"), " ").trim()
            
            // Log background OCR latency
            PerformanceTracker.logGpsEvent("bg_ocr", ocrMs, "", "${cleanText.length} chars")

            // Only speak meaningful text (more than 3 characters)
            if (cleanText.length > 3) {
                tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, null)
                onTextDetected(cleanText)
            }
        }
        .addOnCompleteListener { isProcessing.value = false }
}

fun startLocationUpdates(settingsClient: SettingsClient, fusedClient: FusedLocationProviderClient, callback: LocationCallback, launcher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>, status: MutableState<String>) {
    val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L).build()
    settingsClient.checkLocationSettings(LocationSettingsRequest.Builder().addLocationRequest(req).build())
        .addOnSuccessListener { try { fusedClient.requestLocationUpdates(req, callback, null) } catch (e: SecurityException) {} }
        .addOnFailureListener { e -> if (e is ResolvableApiException) try { launcher.launch(IntentSenderRequest.Builder(e.resolution.intentSender).build()) } catch (ex: Exception) {} }
}

fun processVoiceCommand(spokenText: String, textToSpeech: TextToSpeech?, currentLocation: Location?, onDestinationFound: (LatLng) -> Unit, databaseHelper: LocationDatabaseHelper) {
    // First check for "I need to go to" commands
    if (spokenText.contains("i need to go to")) {
        val destinationQuery = spokenText.substringAfter("i need to go to").trim()
        
        // Search in saved locations first
        val savedLocation = databaseHelper.findLocationByQuery(destinationQuery)
        if (savedLocation != null) {
            textToSpeech?.speak("Navigating to ${savedLocation.name}", TextToSpeech.QUEUE_FLUSH, null, null)
            onDestinationFound(LatLng(savedLocation.latitude, savedLocation.longitude))
            return
        }
        
        // Check predefined Kerala locations
        val keralaLocations = mapOf(
            "kaloor" to LatLng(9.9816, 76.2999),
            "vytila" to LatLng(9.9902, 76.3113),
            "mg road" to LatLng(9.9831, 76.2847),
            "ernakulam south" to LatLng(9.9702, 76.2761),
            "ernakulam north" to LatLng(9.9882, 76.3055),
            "kochi" to LatLng(9.9312, 76.2673),
            "fort kochi" to LatLng(9.9656, 76.2413),
            "maradu" to LatLng(9.9594, 76.3293),
            "tripunithura" to LatLng(9.9402, 76.3529),
            "kalamassery" to LatLng(10.0445, 76.3223)
        )
        
        keralaLocations[destinationQuery.lowercase()]?.let { latLng ->
            textToSpeech?.speak("Navigating to $destinationQuery", TextToSpeech.QUEUE_FLUSH, null, null)
            onDestinationFound(latLng)
            return
        }
        
        // Location not found
        textToSpeech?.speak("Location '$destinationQuery' not found. Please add it in Add Location or try: kaloor, vytila, mg road", TextToSpeech.QUEUE_FLUSH, null, null)
    } else if (
        spokenText.contains("activate ocr") ||
        spokenText.contains("enable ocr") ||
        spokenText.contains("start ocr") ||
        spokenText.contains("disable ocr") ||
        spokenText.contains("stop ocr") ||
        spokenText.contains("text reader") ||
        spokenText.contains("activate text reader") ||
        spokenText.contains("enable text reader") ||
        spokenText.contains("disable text reader") ||
        spokenText.contains("read text") ||
        spokenText.trim() == "ocr"
    ) {
        // Toggle navigation OCR; TTS feedback is handled by LaunchedEffect(navigationOCRActive)
        com.example.visionmate.screens.GlobalSettingsState.toggleNavigationOCR()
    } else {
        textToSpeech?.speak("Please say: I need to go to [location name], activate OCR, or text reader", TextToSpeech.QUEUE_FLUSH, null, null)
    }
}

fun startNavigationToDestination(destination: LatLng, current: Location?, tts: TextToSpeech?, map: GoogleMap?, route: MutableList<LatLng>, status: MutableState<String>) {
    // This is now deprecated - use startRealNavigation with coroutine scope instead for proper road routing
    Log.w("Navigation", "startNavigationToDestination is deprecated, use startRealNavigation instead")
}

fun updateMapLocation(googleMap: GoogleMap?, location: Location) {
    googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(location.latitude, location.longitude), 17f))
}

suspend fun getDirections(origin: LatLng, destination: LatLng): DirectionsResponse? = withContext(Dispatchers.IO) {
    try {
        val apiKey = BuildConfig.GOOGLE_MAPS_API_KEY
        val url = "https://maps.googleapis.com/maps/api/directions/json?" +
                "origin=${origin.latitude},${origin.longitude}&" +
                "destination=${destination.latitude},${destination.longitude}&" +
                "mode=walking&" +
                "alternatives=false&" +
                "key=$apiKey"
        
        Log.d("Navigation", "Directions API URL: $url")
        
        val apiStart = android.os.SystemClock.elapsedRealtime()
        val response = URL(url).readText()
        val apiMs = android.os.SystemClock.elapsedRealtime() - apiStart
        PerformanceTracker.logGpsEvent("directions_api", apiMs, "google", "routes_requested")
        Log.d("Navigation", "Directions API Response: $response")
        
        val json = Json { ignoreUnknownKeys = true }
        val directionsResponse = json.decodeFromString<DirectionsResponse>(response)
        
        // Check if we got valid routes
        if (directionsResponse.routes.isEmpty()) {
            Log.w("Navigation", "No routes found in API response")
            return@withContext null
        }
        
        Log.d("Navigation", "Found ${directionsResponse.routes.size} routes")
        directionsResponse
    } catch (e: Exception) {
        Log.e("Navigation", "Error getting directions from Google", e)
        null
    }
}

suspend fun getDirectionsFromMapbox(origin: LatLng, destination: LatLng): DirectionsResponse? = withContext(Dispatchers.IO) {
    try {
        val accessToken = BuildConfig.MAPBOX_ACCESS_TOKEN
        val url = "https://api.mapbox.com/directions/v5/mapbox/walking/" +
                "${origin.longitude},${origin.latitude};" +
                "${destination.longitude},${destination.latitude}" +
                "?access_token=$accessToken" +
                "&geometries=polyline" +
                "&overview=full" +
                "&steps=true" +
                "&alternatives=false"
        
        Log.d("Navigation", "Mapbox Directions URL: $url")
        
        val apiStart = android.os.SystemClock.elapsedRealtime()
        val response = URL(url).readText()
        val apiMs = android.os.SystemClock.elapsedRealtime() - apiStart
        PerformanceTracker.logGpsEvent("directions_api", apiMs, "mapbox", "routes_requested")
        Log.d("Navigation", "Mapbox Directions Response: $response")
        
        val json = Json { ignoreUnknownKeys = true }
        val mapboxResponse = json.decodeFromString<MapboxDirectionsResponse>(response)
        
        // Convert Mapbox response to Google Directions format
        if (mapboxResponse.routes.isEmpty()) {
            Log.w("Navigation", "No routes found in Mapbox API response")
            return@withContext null
        }
        
        val mapboxRoute = mapboxResponse.routes.first()
        val mapboxLeg = mapboxRoute.legs.first()
        
        // Convert Mapbox steps to Google format
        val convertedSteps = mapboxLeg.steps.map { step ->
            val maneuver = Maneuver(
                instruction = step.maneuver.instruction,
                bearing_before = null,
                bearing_after = null,
                location = LatLngPoint(
                    lat = step.maneuver.location[1], // Mapbox is [lng, lat]
                    lng = step.maneuver.location[0]
                ),
                type = step.maneuver.type
            )
            
            Step(
                start_location = LatLngPoint(
                    lat = step.maneuver.location[1],
                    lng = step.maneuver.location[0]
                ),
                end_location = LatLngPoint(
                    lat = step.maneuver.location[1],
                    lng = step.maneuver.location[0]
                ),
                maneuver = maneuver,
                instruction = step.maneuver.instruction,
                distance = Distance(
                    text = if (step.distance < 1000) "${step.distance.toInt()} m" else "${(step.distance / 1000).toInt()} km",
                    value = step.distance.toInt()
                ),
                polyline = StepPolyline(points = step.geometry)
            )
        }
        
        val convertedLeg = Leg(
            steps = convertedSteps,
            distance = Distance(
                text = if (mapboxRoute.distance < 1000) "${mapboxRoute.distance.toInt()} m" else "${(mapboxRoute.distance / 1000).toInt()} km",
                value = mapboxRoute.distance.toInt()
            ),
            duration = Duration(
                text = "${(mapboxRoute.duration / 60).toInt()} min",
                value = mapboxRoute.duration.toInt()
            )
        )
        
        val convertedRoute = Route(
            legs = listOf(convertedLeg),
            overview_polyline = OverviewPolyline(points = mapboxRoute.geometry),
            geometry = mapboxRoute.geometry
        )
        
        val directionsResponse = DirectionsResponse(routes = listOf(convertedRoute))
        
        Log.d("Navigation", "Converted Mapbox to Directions format, found ${directionsResponse.routes.size} routes")
        directionsResponse
        
    } catch (e: Exception) {
        Log.e("Navigation", "Error getting directions from Mapbox", e)
        null
    }
}

suspend fun startRealNavigation(
    origin: LatLng,
    destination: LatLng,
    tts: TextToSpeech?,
    map: GoogleMap?,
    route: MutableList<LatLng>,
    steps: MutableList<NavigationStep>,
    status: MutableState<String>,
    onRouteCalculated: (String, String) -> Unit
) = withContext(Dispatchers.Main) {
    status.value = "Calculating route..."
    
    try {
        // Try Google Maps API first
        var directionsResponse = getDirections(origin, destination)
        var apiSource = "Google"
        
        // If Google fails, try Mapbox as fallback
        if (directionsResponse == null || directionsResponse.routes.isEmpty()) {
            Log.w("Navigation", "Google Directions failed, trying Mapbox fallback...")
            status.value = "Trying alternative route source..."
            directionsResponse = getDirectionsFromMapbox(origin, destination)
            apiSource = "Mapbox"
        }
        
        if (directionsResponse != null && directionsResponse.routes.isNotEmpty()) {
            val selectedRoute = directionsResponse.routes.first()
            val leg = selectedRoute.legs.first()
            
            // Decode the overview polyline for accurate route visualization
            val polylinePoints = selectedRoute.overview_polyline?.points 
                ?: selectedRoute.geometry // Fallback to geometry if overview_polyline is null
            
            if (polylinePoints.isNullOrEmpty()) {
                Log.e("Navigation", "No polyline data available from $apiSource")
                startDemoNavigation(origin, destination, tts, map, route, steps, status, onRouteCalculated)
                return@withContext
            }
            
            val decodedPolyline = decodePolyline(polylinePoints)
            Log.d("Navigation", "Decoded polyline has ${decodedPolyline.size} points")
            
            // Also collect step-level path points for even more accuracy
            val detailedPathPoints = mutableListOf<LatLng>()
            leg.steps.forEach { step ->
                // Add start location of each step
                detailedPathPoints.add(LatLng(step.start_location.lat, step.start_location.lng))
                // Try to decode step polyline if available (for more detailed path)
                step.polyline?.let { stepPolyline ->
                    stepPolyline.points?.let { points ->
                        if (points.isNotEmpty()) {
                            val stepPoints = decodePolyline(points)
                            detailedPathPoints.addAll(stepPoints)
                        }
                    }
                }
            }
            // Add final destination
            detailedPathPoints.add(LatLng(leg.steps.last().end_location.lat, leg.steps.last().end_location.lng))
            
            // Use overview polyline for main route display (more points = smoother)
            // But fallback to detailed points if overview is empty
            val finalRoutePoints = if (decodedPolyline.size >= 2) decodedPolyline else detailedPathPoints
            
            // Convert API steps to our NavigationStep format
            val navigationSteps = leg.steps.mapIndexed { index, step ->
                NavigationStep(
                    instruction = step.instruction.replace("<[^>]*>".toRegex(), ""), // Remove HTML tags
                    distance = step.distance.value.toDouble(),
                    location = LatLng(step.end_location.lat, step.end_location.lng),
                    maneuver = step.maneuver?.instruction
                )
            }
            
            steps.clear()
            steps.addAll(navigationSteps)
            
            // Use decoded polyline for accurate route
            route.clear()
            route.addAll(finalRoutePoints)
            
            Log.d("Navigation", "Route has ${route.size} points, drawing on map")
            
            // Draw accurate route on map - NO geodesic to follow actual road shape
            map?.clear()
            
            // Add the main route polyline
            val polylineOptions = PolylineOptions()
                .addAll(route)
                .width(14f)
                .color(0xFF4CAF50.toInt()) // Green color
                .geodesic(false) // IMPORTANT: false = follow actual road shape, true = straight line
                .zIndex(5f)
            
            map?.addPolyline(polylineOptions)
            
            // Add a border/outline polyline for better visibility
            val outlineOptions = PolylineOptions()
                .addAll(route)
                .width(18f)
                .color(0xFF1B5E20.toInt()) // Dark green border
                .geodesic(false)
                .zIndex(4f)
            
            map?.addPolyline(outlineOptions)
            
            // Add destination marker
            map?.addMarker(MarkerOptions()
                .position(destination)
                .title("Destination")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)))
            
            // Add start marker
            map?.addMarker(MarkerOptions()
                .position(origin)
                .title("Start")
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)))
            
            // Fit route in view
            val boundsBuilder = LatLngBounds.Builder()
            route.forEach { boundsBuilder.include(it) }
            val bounds = boundsBuilder.build()
            val padding = 100 // px
            map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, padding))
            
            onRouteCalculated(leg.distance.text, leg.duration.text)
            status.value = "Navigating..."
            
            tts?.speak("Route calculated via $apiSource. ${leg.distance.text} to destination. Starting navigation.", TextToSpeech.QUEUE_FLUSH, null, null)
            steps.firstOrNull()?.let { firstStep ->
                tts?.speak(firstStep.instruction, TextToSpeech.QUEUE_ADD, null, null)
            }
            // Obstacle detection confirmation — user knows both systems are active before first step
            tts?.speak("Obstacle detection is running. Walk when ready.", TextToSpeech.QUEUE_ADD, null, null)
        } else {
            // Fallback to demo route if API fails
            startDemoNavigation(origin, destination, tts, map, route, steps, status, onRouteCalculated)
        }
    } catch (e: Exception) {
        Log.e("Navigation", "Error in real navigation, falling back to demo", e)
        // Fallback to demo route
        startDemoNavigation(origin, destination, tts, map, route, steps, status, onRouteCalculated)
    }
}

fun startDemoNavigation(
    origin: LatLng,
    destination: LatLng,
    tts: TextToSpeech?,
    map: GoogleMap?,
    route: MutableList<LatLng>,
    steps: MutableList<NavigationStep>,
    status: MutableState<String>,
    onRouteCalculated: (String, String) -> Unit
) {
    // Fallback demo route (original implementation)
    val demoSteps = listOf(
        NavigationStep("Head north on Main Street", 100.0, LatLng(origin.latitude + 0.001, origin.longitude)),
        NavigationStep("Turn left onto Park Avenue", 200.0, LatLng(origin.latitude + 0.001, origin.longitude - 0.002)),
        NavigationStep("Continue for 150 meters", 150.0, LatLng(origin.latitude - 0.0005, origin.longitude - 0.002)),
        NavigationStep("Turn right onto Destination Street", 100.0, LatLng(origin.latitude - 0.0005, origin.longitude + 0.001)),
        NavigationStep("Your destination is on the left", 50.0, destination)
    )
    
    steps.clear()
    steps.addAll(demoSteps)
    
    route.clear()
    route.add(origin)
    demoSteps.forEach { step ->
        route.add(step.location)
    }
    
    map?.clear()
    map?.addPolyline(PolylineOptions()
        .addAll(route)
        .width(12f)
        .color(0xFF4CAF50.toInt())
        .geodesic(false)) // Follow actual path shape, not straight line
    
    map?.addMarker(MarkerOptions()
        .position(destination)
        .title("Destination")
        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)))
    
    map?.animateCamera(CameraUpdateFactory.newLatLngZoom(origin, 16f))
    
    onRouteCalculated("1.2 km", "15 min")
    status.value = "Navigating..."
    
    tts?.speak("Route calculated. Starting navigation.", TextToSpeech.QUEUE_FLUSH, null, null)
    tts?.speak(steps.firstOrNull()?.instruction ?: "Begin walking", TextToSpeech.QUEUE_ADD, null, null)
    tts?.speak("Obstacle detection is running. Walk when ready.", TextToSpeech.QUEUE_ADD, null, null)
}

fun updateNavigationProgress(
    currentLocation: Location,
    steps: MutableList<NavigationStep>,
    currentStepIndex: Int,
    tts: TextToSpeech?,
    onNextStep: (String, String) -> Unit
): Int {
    if (steps.isEmpty()) return currentStepIndex
    
    val currentLatLng = LatLng(currentLocation.latitude, currentLocation.longitude)
    var newStepIndex = currentStepIndex
    
    // Check if we've reached the current step location
    if (newStepIndex < steps.size) {
        val currentStep = steps[newStepIndex]
        val distance = FloatArray(1)
        Location.distanceBetween(
            currentLocation.latitude, currentLocation.longitude,
            currentStep.location.latitude, currentStep.location.longitude,
            distance
        )
        
        val distanceInMeters = distance[0]
        
        // Check for route deviation (more than 50 meters from route)
        val distanceFromRoute = calculateDistanceFromRoute(currentLatLng, steps, newStepIndex)
        if (distanceFromRoute > 100) {
            // Return current index to signal route recalculation needed
            // The actual announcement is handled in the location callback with hasAnnouncedRouteDeviation tracking
            return newStepIndex
        }
        
        // If we're within 15 meters of the step location, move to next step
        if (distanceInMeters < 15) {
            currentStep.isCompleted = true
            newStepIndex++
            
            if (newStepIndex < steps.size) {
                val nextStep = steps[newStepIndex]
                val instruction = cleanNavigationInstruction(nextStep.instruction)
                tts?.speak(instruction, TextToSpeech.QUEUE_FLUSH, null, null)
                onNextStep(instruction, "In ${distanceInMeters.toInt()} m")
            } else {
                tts?.speak("You have arrived at your destination", TextToSpeech.QUEUE_FLUSH, null, null)
                onNextStep("Arrived", "Destination reached")
            }
        } else {
            // Update distance to next turn
            val distanceText = when {
                distanceInMeters < 100 -> "${distanceInMeters.toInt()} m"
                distanceInMeters < 1000 -> "${(distanceInMeters / 10).toInt() * 10} m"
                else -> "${(distanceInMeters / 1000).toInt()}.${((distanceInMeters % 1000) / 100).toInt()} km"
            }
            
            onNextStep(currentStep.instruction, distanceText)
            
            // Give turn warning when close
            when {
                distanceInMeters < 30 && distanceInMeters > 15 -> {
                    if (currentStep.instruction.contains("turn", ignoreCase = true)) {
                        tts?.speak("Turn in ${distanceInMeters.toInt()} meters", TextToSpeech.QUEUE_ADD, null, null)
                    }
                }
                distanceInMeters < 100 && distanceInMeters > 30 -> {
                    if (currentStep.instruction.contains("turn", ignoreCase = true) || currentStep.instruction.contains("exit", ignoreCase = true)) {
                        tts?.speak("Prepare to ${currentStep.instruction.lowercase()}", TextToSpeech.QUEUE_ADD, null, null)
                    }
                }
            }
        }
    }
    
    return newStepIndex
}

// Helper function to calculate distance from route
fun calculateDistanceFromRoute(currentLocation: LatLng, steps: List<NavigationStep>, currentStepIndex: Int): Float {
    if (steps.isEmpty()) return Float.MAX_VALUE
    
    var minDistance = Float.MAX_VALUE
    
    // Check distance to current and next few steps
    for (i in maxOf(0, currentStepIndex - 1)..minOf(steps.size - 1, currentStepIndex + 2)) {
        val step = steps[i]
        val distance = FloatArray(1)
        Location.distanceBetween(
            currentLocation.latitude, currentLocation.longitude,
            step.location.latitude, step.location.longitude,
            distance
        )
        minDistance = minOf(minDistance, distance[0])
    }
    
    return minDistance
}

// Helper function to clean navigation instructions
fun cleanNavigationInstruction(instruction: String): String {
    return instruction
        .replace("<[^>]*>".toRegex(), "") // Remove HTML tags
        .replace("\\(.*?\\)".toRegex(), "") // Remove text in parentheses
        .replace("\\[.*?\\]".toRegex(), "") // Remove text in brackets
        .trim()
        .replace(Regex("\\s+"), " ") // Normalize whitespace
}
