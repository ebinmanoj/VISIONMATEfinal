package com.example.visionmate.screens

import android.app.ActivityManager
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings as AndroidSettings
import android.speech.RecognizerIntent
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.visionmate.R
import com.example.visionmate.components.HomeTitleBar
import com.example.visionmate.data.AlertVerbosity
import com.example.visionmate.data.LocationDatabaseHelper
import com.example.visionmate.data.SavedLocation
import com.example.visionmate.data.User
import com.example.visionmate.navigation.Screen
import com.example.visionmate.service.VisionEngineService
import com.example.visionmate.ui.theme.*
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.*

// ─── Camera Source Enum ───────────────────────────────────────────────────────────

/**
 * Which physical camera source the app should capture frames from.
 *
 * Selected in the Settings panel on [HomeScreen] and persisted in [AppSettings].
 * Checked at runtime by [CameraStreamScreen], [ObstacleDetectionScreen], and
 * [OCRTextRecognitionScreen] to decide whether to use [MobileCameraViewer] or
 * [MjpegStreamViewer].
 */
enum class CameraSource {
    /** Use the phone's own back camera via CameraX ([MobileCameraViewer]). */
    MOBILE_CAMERA,
    /** Use a remote ESP32-CAM module's MJPEG/JPEG HTTP stream ([MjpegStreamViewer]). */
    ESP32_CAMERA
}

// ─── App Settings Data Class ─────────────────────────────────────────────────────────

/**
 * Immutable snapshot of all user-configurable feature toggles and preferences.
 *
 * Held inside [SettingsState] and updated via copy-on-write (`settings.copy(...)`).
 * Because it is a `data class`, Compose can detect exactly which field changed and
 * only recompose the UI elements that depend on it.
 *
 * @property voiceNavigation    `true` if turn-by-turn voice guidance is enabled in GPS navigation.
 * @property obstacleDetection  `true` if obstacle detection ML overlay is enabled globally.
 * @property ocrRecognition     `true` if OCR text recognition is enabled globally.
 * @property tripleTapGesture   `true` if a triple-tap on [HomeContent] opens OCR.
 * @property doubleTapGesture   `true` if a double-tap on [HomeContent] opens GPS Navigation.
 * @property singleTapGesture   `true` if a single-tap on [HomeContent] opens Obstacle Detection.
 * @property voiceControlEnabled `true` if tap gestures launch voice recognition instead of
 *                               navigating directly. Mutually exclusive with [tapControlEnabled].
 * @property tapControlEnabled  `true` if tap gestures navigate directly without voice. Mutually
 *                               exclusive with [voiceControlEnabled].
 * @property cameraSource       Which camera hardware to use — see [CameraSource].
 */
data class AppSettings(
    var voiceNavigation: Boolean = true,
    var obstacleDetection: Boolean = true,
    var ocrRecognition: Boolean = true,
    var tripleTapGesture: Boolean = true,
    var doubleTapGesture: Boolean = true,
    var singleTapGesture: Boolean = true,
    var voiceControlEnabled: Boolean = false,
    var tapControlEnabled: Boolean = true,
    var cameraSource: CameraSource = CameraSource.ESP32_CAMERA,
    var alertVerbosity: AlertVerbosity = AlertVerbosity.NORMAL
)

// ─── Settings State Holder ──────────────────────────────────────────────────────────

/**
 * Observable state holder for the app-wide settings exposed by [AppSettings].
 *
 * The [settings] property uses Compose’s `mutableStateOf` so any Composable that
 * reads it will automatically recompose when any field changes. All mutations are
 * channelled through named `update*` functions that use copy-on-write semantics,
 * ensuring atomicity and keeping state changes visible across the entire composition.
 *
 * ## Why a class instead of a ViewModel?
 * VisionMate does not use MVVM. [SettingsState] is instantiated once as
 * [GlobalSettingsState] (below) so that all screen composables can share the same
 * live settings without passing the object through every function call.
 *
 * ## Navigation OCR
 * In addition to [AppSettings], [SettingsState] owns [navigationOCRActive] — a
 * separate toggle for overlaying OCR on the GPS navigation screen. It is toggled
 * by a volume-down long-press in [MainActivity] via [toggleNavigationOCR] and
 * resets to `false` when the user leaves [GPSNavigationScreen] via [resetNavigationOCR].
 */
class SettingsState {
    /** The current settings snapshot. Reading this inside a Composable auto-subscribes for changes. */
    var settings by mutableStateOf(AppSettings())
        private set

    /** Updates [AppSettings.voiceNavigation] and triggers recomposition. */
    fun updateVoiceNavigation(enabled: Boolean) { settings = settings.copy(voiceNavigation = enabled) }
    /** Updates [AppSettings.obstacleDetection] and triggers recomposition. */
    fun updateObstacleDetection(enabled: Boolean) { settings = settings.copy(obstacleDetection = enabled) }
    /** Updates [AppSettings.ocrRecognition] and triggers recomposition. */
    fun updateOCRRecognition(enabled: Boolean) { settings = settings.copy(ocrRecognition = enabled) }
    /** Updates [AppSettings.tripleTapGesture] and triggers recomposition. */
    fun updateTripleTapGesture(enabled: Boolean) { settings = settings.copy(tripleTapGesture = enabled) }
    /** Updates [AppSettings.doubleTapGesture] and triggers recomposition. */
    fun updateDoubleTapGesture(enabled: Boolean) { settings = settings.copy(doubleTapGesture = enabled) }
    /** Updates [AppSettings.singleTapGesture] and triggers recomposition. */
    fun updateSingleTapGesture(enabled: Boolean) { settings = settings.copy(singleTapGesture = enabled) }

    /**
     * Switches to voice-control mode. Enabling voice control automatically disables
     * tap control (the two modes are mutually exclusive — the user can’t have both
     * a tap launch navigation AND a tap launch voice recognition simultaneously).
     */
    fun updateVoiceControlEnabled(enabled: Boolean) {
        settings = settings.copy(voiceControlEnabled = enabled, tapControlEnabled = !enabled)
    }

    /**
     * Switches to tap-control mode. Enabling tap control automatically disables
     * voice control (same mutual-exclusion rule as [updateVoiceControlEnabled]).
     */
    fun updateTapControlEnabled(enabled: Boolean) {
        settings = settings.copy(tapControlEnabled = enabled, voiceControlEnabled = !enabled)
    }

    /**
     * Toggles between Tap and Voice control modes.
     * Triggered by volume-down long-press in [MainActivity].
     */
    fun toggleControlMode() {
        if (settings.voiceControlEnabled) updateTapControlEnabled(true)
        else updateVoiceControlEnabled(true)
    }

    /** Updates the active camera source ([CameraSource.MOBILE_CAMERA] or [CameraSource.ESP32_CAMERA]). */
    fun updateCameraSource(source: CameraSource) {
        settings = settings.copy(cameraSource = source)
    }

    /** Updates [AppSettings.alertVerbosity] and triggers recomposition. */
    fun updateAlertVerbosity(verbosity: AlertVerbosity) {
        settings = settings.copy(alertVerbosity = verbosity)
    }

    /**
     * Whether OCR is currently active while on the GPS navigation screen.
     *
     * Starts as `false`; toggled by voice command in [GPSNavigationScreen].
     * Reset to `false` when leaving [GPSNavigationScreen].
     */
    var navigationOCRActive by mutableStateOf(false)
        private set

    /** Flips [navigationOCRActive] between `true` and `false`. */
    fun toggleNavigationOCR() { navigationOCRActive = !navigationOCRActive }
    /** Resets [navigationOCRActive] to `false` (called when leaving GPS nav screen). */
    fun resetNavigationOCR() { navigationOCRActive = false }
}

/**
 * Process-wide singleton [SettingsState] instance.
 *
 * Declared at the top level so that every screen composable (Obstacle Detection, OCR,
 * GPS Navigation, Camera Stream, etc.) can read settings without receiving them as
 * function parameters. Treated as app-global mutable state.
 *
 * **Thread safety:** [SettingsState.settings] uses Compose’s `mutableStateOf` which
 * is confined to the main thread. All updates must be made on the main thread.
 */
val GlobalSettingsState = SettingsState()

/**
 * Speaks [text] aloud using a short-lived [android.speech.tts.TextToSpeech] instance.
 *
 * Creates a new TTS engine, speaks once with [android.speech.tts.TextToSpeech.QUEUE_FLUSH]
 * (replacing any previously queued speech), then schedules a 2-second delayed shutdown
 * via [android.os.Handler] so the engine has time to finish before being released.
 *
 * This is a fire-and-forget helper used by [HomeContent] tap-gesture handlers to give
 * audio feedback before navigating to a feature screen (e.g., “Opening GPS Navigation”).
 *
 * **Note:** A new TTS instance is created on every call. For sustained speech (e.g.,
 * obstacle detection announcements) the caller owns its own long-lived TTS instance
 * instead of using this function.
 *
 * @param text    The string to speak out loud.
 * @param context An Android [android.content.Context] used to initialise the TTS engine.
 */
fun speakText(text: String, context: android.content.Context) {
    var tts: android.speech.tts.TextToSpeech? = null
    tts = android.speech.tts.TextToSpeech(context) { status ->
        if (status == android.speech.tts.TextToSpeech.SUCCESS) {
            tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, null)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tts?.shutdown() }, 2000)
        }
    }
}

/**
 * A single entry in the side-navigation drawer.
 *
 * @property title Human-readable label shown next to the icon (e.g. "Home", "Settings").
 * @property icon  [ImageVector] displayed as the leading icon for the drawer item.
 * @property route Logical route identifier matching a [com.example.visionmate.navigation.Screen] value.
 */
data class NavigationItem(val title: String, val icon: ImageVector, val route: String)

/**
 * Root composable for the Home section of VisionMate.
 *
 * Hosts a [ModalNavigationDrawer] that lets the user switch between three top-level tabs:
 * **Home** (feature grid + control hints), **Settings** (toggle switches), and
 * **Add Location** (inline [AddLocationScreen]).
 *
 * A [BackHandler] ensures that pressing system Back while inside the Settings or
 * Add Location tab navigates back to the Home tab instead of exiting the app.
 *
 * The drawer header shows the first letter of [currentUser]'s name as an avatar.
 * The drawer footer exposes a Logout item (red) that calls [onLogout].
 *
 * @param onLogout                    Called when the user taps **Logout** in the drawer.
 * @param onNavigateToCamera          Called to open the Camera Stream screen.
 * @param onNavigateToObstacleDetection Called to open the Obstacle Detection screen.
 * @param onNavigateToOCR             Called to open the OCR Text Recognition screen.
 * @param onNavigateToGPS             Called to open GPS Navigation.
 *                                    Receives `(destination: LatLng?, enableOCR: Boolean,
 *                                    enableObstacle: Boolean)` — all may be `null`/`false`
 *                                    for an unguided launch.
 * @param onNavigateToAddLocation     Called to open the standalone Add Location screen
 *                                    (only used from outside the drawer / voice commands).
 * @param currentUser                 The signed-in [User] object, or `null` on first load.
 *                                    Used to populate the drawer avatar and welcome text.
 * @param onNavigateToProfile         Called to open the Profile edit screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onLogout: () -> Unit,
    onNavigateToCamera: () -> Unit,
    onNavigateToObstacleDetection: () -> Unit,
    onNavigateToOCR: () -> Unit,
    onNavigateToGPS: (LatLng?, Boolean, Boolean) -> Unit,
    onNavigateToAddLocation: () -> Unit,
    currentUser: User? = null,
    onNavigateToProfile: () -> Unit = {}
) {
    val firstName = currentUser?.name?.split(" ")?.first() ?: ""
    var selectedItem by remember { mutableStateOf(0) }

    // When inside Settings (1) or Add Location (2), system back returns to Home tab
    BackHandler(enabled = selectedItem != 0) {
        selectedItem = 0
    }

    var drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = DarkSurface,
                drawerContentColor = TextWhite
            ) {
                // Drawer header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(DarkBackground, DarkSurface)
                            )
                        ),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(CyanAccent, TealAccent)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (firstName.isNotBlank()) firstName.first().uppercaseChar().toString() else "V",
                                color = DarkBackground,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            if (currentUser != null) currentUser.name.uppercase() else "VISIONMATE",
                            color = TextWhite,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        )
                        Text(
                            if (currentUser != null) currentUser.email else "Smart Vision Assistant",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                // Accent line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(CyanAccent.copy(alpha = 0.6f), Color.Transparent)
                            )
                        )
                )

                Spacer(modifier = Modifier.height(12.dp))

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Home, null, tint = if (selectedItem == 0) CyanAccent else TextSecondary) },
                    label = { Text("Home", color = if (selectedItem == 0) CyanAccent else TextWhite) },
                    selected = selectedItem == 0,
                    onClick = { selectedItem = 0; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = CyanAccent.copy(alpha = 0.1f),
                        unselectedContainerColor = Color.Transparent
                    )
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, null, tint = if (selectedItem == 1) CyanAccent else TextSecondary) },
                    label = { Text("Settings", color = if (selectedItem == 1) CyanAccent else TextWhite) },
                    selected = selectedItem == 1,
                    onClick = { selectedItem = 1; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = CyanAccent.copy(alpha = 0.1f),
                        unselectedContainerColor = Color.Transparent
                    )
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Add, null, tint = if (selectedItem == 2) CyanAccent else TextSecondary) },
                    label = { Text("Add Location", color = if (selectedItem == 2) CyanAccent else TextWhite) },
                    selected = selectedItem == 2,
                    onClick = { selectedItem = 2; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = CyanAccent.copy(alpha = 0.1f),
                        unselectedContainerColor = Color.Transparent
                    )
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Info, null, tint = if (selectedItem == 3) CyanAccent else TextSecondary) },
                    label = { Text("Status", color = if (selectedItem == 3) CyanAccent else TextWhite) },
                    selected = selectedItem == 3,
                    onClick = { selectedItem = 3; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = CyanAccent.copy(alpha = 0.1f),
                        unselectedContainerColor = Color.Transparent
                    )
                )

                Spacer(modifier = Modifier.weight(1f))

                HorizontalDivider(color = DarkBorder)

                NavigationDrawerItem(
                    icon = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = StatusRed) },
                    label = { Text("Logout", color = StatusRed) },
                    selected = false,
                    onClick = onLogout,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Color.Transparent
                    )
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DarkBackground)
        ) {
            HomeTitleBar(
                userName = firstName,
                onMenuClick = { scope.launch { drawerState.open() } },
                onProfileClick = onNavigateToProfile
            )
            when (selectedItem) {
                0 -> HomeContent(
                    onNavigateToObstacleDetection = onNavigateToObstacleDetection,
                    onNavigateToOCR = onNavigateToOCR,
                    onNavigateToGPS = { destination, enableOCR, enableObstacle ->
                        onNavigateToGPS(destination, enableOCR, enableObstacle)
                    },
                    onNavigateToCamera = onNavigateToCamera
                )
                1 -> SettingsContent()
                2 -> AddLocationScreen(onBackClick = { selectedItem = 0 }, onLocationAdded = { })
                3 -> StatusContent()
            }
        }
    }
}

/**
 * The main interactive surface of the Home tab.
 *
 * Detects **single / double / triple taps** over the full screen and routes them to
 * features according to the current [GlobalSettingsState]:
 *
 * | Tap count | Voice control ON             | Tap control ON                |
 * |-----------|------------------------------|-------------------------------|
 * | 1         | Opens speech recognition     | Obstacle Detection (if enabled)|
 * | 2         | Opens GPS Navigation         | GPS Navigation                |
 * | 3         | Opens OCR (if enabled)       | OCR (if triple-tap enabled)   |
 *
 * When voice control is active and speech is captured, the transcript is passed to
 * [processVoiceCommand] for intent dispatch.
 *
 * Below the gesture-capture layer the composable renders:
 * - A hero card with the smart-glasses image and active control mode badge.
 * - A 2×2 feature card grid (Obstacle Detection, GPS, OCR Reader, SOS).
 * - A contextual hints card (voice prompts or tap shortcut list).
 *
 * @param onNavigateToObstacleDetection Forwarded to the single-tap / voice handler.
 * @param onNavigateToOCR               Forwarded to the triple-tap / voice handler.
 * @param onNavigateToGPS               Forwarded to the double-tap / voice handler.
 *                                      Receives `(destination, enableOCR, enableObstacle)`.
 * @param onNavigateToCamera            Forwarded to the voice command "enable camera" handler.
 */
@Composable
fun HomeContent(
    onNavigateToObstacleDetection: () -> Unit,
    onNavigateToOCR: () -> Unit,
    onNavigateToGPS: (LatLng?, Boolean, Boolean) -> Unit,
    onNavigateToCamera: () -> Unit
) {
    val context = LocalContext.current
    val settings = GlobalSettingsState.settings
    val scope = rememberCoroutineScope()
    val databaseHelper = remember { LocationDatabaseHelper(context) }

    DisposableEffect(Unit) {
        onDispose { databaseHelper.close() }
    }

    var isListening by remember { mutableStateOf(false) }

    // Announce mode change via TTS when control mode is toggled (skip initial composition)
    var controlModeInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(settings.tapControlEnabled) {
        if (controlModeInitialized) {
            val msg = if (settings.tapControlEnabled) "Tap control activated" else "Voice control activated"
            speakText(msg, context)
        } else {
            controlModeInitialized = true
        }
    }

    // Voice recognition launcher
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            spokenText?.let { results ->
                if (results.isNotEmpty()) {
                    val command = results[0].lowercase()
                    processVoiceCommand(command.lowercase(), context, databaseHelper, onNavigateToObstacleDetection, onNavigateToOCR, onNavigateToGPS, onNavigateToCamera)
                }
            }
        }
        isListening = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .pointerInput(Unit) {
                var tapCount = 0
                var lastTapTime = 0L

                detectTapGestures(
                    onTap = {
                        val currentTime = System.currentTimeMillis()

                        if (currentTime - lastTapTime < 300) {
                            tapCount++
                        } else {
                            tapCount = 1
                        }

                        lastTapTime = currentTime

                        scope.launch {
                            kotlinx.coroutines.delay(350)

                            when (tapCount) {
                                1 -> {
                                    if (settings.voiceControlEnabled && !isListening) {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your command")
                                        }
                                        speechLauncher.launch(intent)
                                        isListening = true
                                    } else if (settings.tapControlEnabled) {
                                        if (settings.singleTapGesture) {
                                            speakText("Opening Obstacle Detection", context)
                                            onNavigateToObstacleDetection()
                                        }
                                    }
                                }
                                2 -> {
                                    speakText("Opening GPS Navigation", context)
                                    onNavigateToGPS(null, false, false)
                                }
                                3 -> {
                                    if (settings.tripleTapGesture && settings.ocrRecognition) {
                                        speakText("Opening OCR Detection", context)
                                        onNavigateToOCR()
                                    }
                                }
                            }

                            tapCount = 0
                        }
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Smart glasses hero card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(id = R.drawable.smart_glasses_hero),
                        contentDescription = "Smart Glasses",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        DarkBackground.copy(alpha = 0.85f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "VisionMate",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextWhite
                        )
                        Text(
                            text = "Smart Vision Assistant",
                            fontSize = 13.sp,
                            color = CyanAccent
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        // Control mode indicator
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(CyanAccent.copy(alpha = 0.15f))
                                .border(1.dp, CyanAccent.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (settings.voiceControlEnabled) "Voice Control Active"
                                else if (settings.tapControlEnabled) "Tap Control Active"
                                else "No Control Method",
                                fontSize = 12.sp,
                                color = CyanAccent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Feature cards grid
            Text(
                text = "Features",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite
            )

            // Row 1 - Obstacle Detection & GPS Navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FeatureCard(
                    title = "Obstacle Detection",
                    subtitle = "Object alerts",
                    icon = Icons.Outlined.Visibility,
                    modifier = Modifier.weight(1f)
                )
                FeatureCard(
                    title = "GPS Navigation",
                    subtitle = "Voice guided routes",
                    icon = Icons.Outlined.Navigation,
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2 - OCR & SOS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FeatureCard(
                    title = "OCR Reader",
                    subtitle = "Text recognition",
                    icon = Icons.Outlined.TextFields,
                    modifier = Modifier.weight(1f)
                )
                FeatureCard(
                    title = "SOS",
                    subtitle = "Long press volume up",
                    icon = Icons.Outlined.Warning,
                    modifier = Modifier.weight(1f)
                )
            }

            // Voice/Tap control section
            if (settings.voiceControlEnabled) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (isListening) {
                            Text(
                                text = "Listening...",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = StatusYellow
                            )
                        } else {
                            Text(
                                text = "Touch anywhere to speak",
                                fontSize = 16.sp,
                                color = StatusGreen,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Say: \"Enable OCR detection\" or \"Enable obstacle detection\"",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (settings.tapControlEnabled) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "Tap Shortcuts",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextWhite
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        TapShortcutRow("Single Tap", "Obstacle Detection")
                        Spacer(modifier = Modifier.height(8.dp))
                        TapShortcutRow("Double Tap", "GPS Navigation")
                        Spacer(modifier = Modifier.height(8.dp))
                        TapShortcutRow("Triple Tap", "OCR Reader")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * A single row in the "Tap Shortcuts" hint card, showing [gesture] on the left
 * (pill-badge, cyan) and its mapped [action] label on the right.
 *
 * @param gesture Short gesture label such as "Single Tap" or "Double Tap".
 * @param action  Feature name triggered by the gesture, e.g. "GPS Navigation".
 */
@Composable
private fun TapShortcutRow(gesture: String, action: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(CyanAccent.copy(alpha = 0.1f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = gesture,
                fontSize = 12.sp,
                color = CyanAccent,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = action,
            fontSize = 13.sp,
            color = TextSecondary
        )
    }
}

/**
 * An informational card representing a single VisionMate feature.
 *
 * The card is purely decorative / descriptive — it does **not** have a click handler.
 * Feature launching is handled by the tap-gesture layer in [HomeContent].
 *
 * @param title    Primary feature name shown in bold at the bottom of the card
 *                 (e.g. "Obstacle Detection").
 * @param subtitle Short one-line description shown in a smaller muted font
 *                 (e.g. "Object alerts").
 * @param icon     [ImageVector] icon centred inside a cyan-tinted rounded square at the top.
 * @param modifier Optional [Modifier] for sizing or weight in the parent [Row].
 */
@Composable
fun FeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(140.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .border(1.dp, DarkBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CyanAccent.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = CyanAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }
    }
}

/**
 * Full-screen settings list composable displayed when the user selects the
 * **Settings** tab in the [HomeScreen] navigation drawer.
 *
 * Reads the current configuration from [GlobalSettingsState] and renders three
 * collapsible sections:
 *
 * 1. **Feature Settings** — toggles for GPS Voice, Obstacle Alerts, OCR Reading.
 * 2. **Camera Source** — radio-style cards for Mobile Camera vs. ESP32 Camera.
 * 3. **Control Method** — mutually exclusive Voice Control / Tap Control toggles;
 *    when Tap Control is active, a fourth sub-section of gesture assignments appears.
 *
 * All toggles write back directly to [GlobalSettingsState] so changes are reflected
 * app-wide immediately (e.g. [HomeContent] gesture behaviour, [ObstacleDetectionScreen]
 * active camera source, etc.).
 */
@Composable
fun SettingsContent() {
    val settings = GlobalSettingsState.settings

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Feature Settings",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite
            )
        }
        item { SettingsCard("GPS Voice", "Voice navigation support", settings.voiceNavigation) { GlobalSettingsState.updateVoiceNavigation(it) } }
        item { SettingsCard("Obstacle Alerts", "Detect nearby objects", settings.obstacleDetection) { GlobalSettingsState.updateObstacleDetection(it) } }

        // Alert verbosity selector — only shown when obstacle detection is enabled
        if (settings.obstacleDetection) {
            item {
                Text(
                    "Alert Frequency",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }
            item {
                AlertVerbosityCard(
                    title = "Minimal",
                    desc = "Only critical alerts \u2014 new objects and approaching threats",
                    selected = settings.alertVerbosity == AlertVerbosity.MINIMAL
                ) { GlobalSettingsState.updateAlertVerbosity(AlertVerbosity.MINIMAL) }
            }
            item {
                AlertVerbosityCard(
                    title = "Normal",
                    desc = "Balanced alerts \u2014 changes in distance and direction",
                    selected = settings.alertVerbosity == AlertVerbosity.NORMAL
                ) { GlobalSettingsState.updateAlertVerbosity(AlertVerbosity.NORMAL) }
            }
            item {
                AlertVerbosityCard(
                    title = "Verbose",
                    desc = "Frequent updates \u2014 objects re-announced often",
                    selected = settings.alertVerbosity == AlertVerbosity.VERBOSE
                ) { GlobalSettingsState.updateAlertVerbosity(AlertVerbosity.VERBOSE) }
            }
        }

        item { SettingsCard("OCR Reading", "Read text aloud", settings.ocrRecognition) { GlobalSettingsState.updateOCRRecognition(it) } }

        item {
            HorizontalDivider(
                color = DarkBorder,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
        item {
            Text(
                "Camera Source",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite
            )
        }
        item {
            CameraSourceCard(
                title = "Mobile Camera",
                desc = "Use this device's camera",
                selected = settings.cameraSource == CameraSource.MOBILE_CAMERA
            ) { GlobalSettingsState.updateCameraSource(CameraSource.MOBILE_CAMERA) }
        }
        item {
            CameraSourceCard(
                title = "ESP32 Camera",
                desc = "Use ESP32 camera over WiFi",
                selected = settings.cameraSource == CameraSource.ESP32_CAMERA
            ) { GlobalSettingsState.updateCameraSource(CameraSource.ESP32_CAMERA) }
        }

        item {
            HorizontalDivider(
                color = DarkBorder,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
        item {
            Text(
                "Control Method",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite
            )
        }
        item { SettingsCard("Voice Control", "Use voice commands", settings.voiceControlEnabled) { GlobalSettingsState.updateVoiceControlEnabled(it) } }
        item { SettingsCard("Tap Control", "Use tap gestures", settings.tapControlEnabled) { GlobalSettingsState.updateTapControlEnabled(it) } }

        if (settings.tapControlEnabled) {
            item {
                HorizontalDivider(
                    color = DarkBorder,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            item {
                Text(
                    "Tap Shortcuts",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                )
            }
            item { SettingsCard("Single Tap - Obstacle", "Tap once anywhere", settings.singleTapGesture) { GlobalSettingsState.updateSingleTapGesture(it) } }
            item { SettingsCard("Double Tap - GPS", "Tap twice anywhere", settings.doubleTapGesture) { GlobalSettingsState.updateDoubleTapGesture(it) } }
            item { SettingsCard("Triple Tap - OCR", "Tap three times", settings.tripleTapGesture) { GlobalSettingsState.updateTripleTapGesture(it) } }
        }
    }
}

/**
 * A reusable toggle row card used inside [SettingsContent] for boolean settings.
 *
 * @param title    Primary label shown in bold white (e.g. "GPS Voice").
 * @param desc     Short secondary description in muted text (e.g. "Voice navigation support").
 * @param enabled  Current state of the toggle switch.
 * @param onToggle Callback invoked when the user interacts with the [Switch].
 */
@Composable
fun SettingsCard(title: String, desc: String, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
    ) {
        Row(
            modifier = Modifier
                .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = TextWhite)
                Text(desc, fontSize = 12.sp, color = TextSecondary)
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = DarkBackground,
                    checkedTrackColor = CyanAccent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = DarkCard,
                    uncheckedBorderColor = DarkBorder
                )
            )
        }
    }
}

/**
 * A selectable card for choosing the active camera source inside [SettingsContent].
 *
 * When [selected] is `true` the card has a cyan tint border/background to visually indicate
 * the current selection. Tapping the card or the [RadioButton] calls [onSelect].
 *
 * @param title    Camera source name, e.g. "Mobile Camera" or "ESP32 Camera".
 * @param desc     One-line description, e.g. "Use this device's camera".
 * @param selected Whether this source is currently active.
 * @param onSelect Callback that should call [GlobalSettingsState.updateCameraSource].
 */
@Composable
fun CameraSourceCard(title: String, desc: String, selected: Boolean, onSelect: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) CyanAccent.copy(alpha = 0.08f) else DarkCardVariant
        ),
        onClick = onSelect
    ) {
        Row(
            modifier = Modifier
                .border(
                    1.dp,
                    if (selected) CyanAccent.copy(alpha = 0.3f) else DarkBorder,
                    RoundedCornerShape(14.dp)
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(
                    selectedColor = CyanAccent,
                    unselectedColor = TextSecondary
                )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = TextWhite)
                Text(desc, fontSize = 12.sp, color = TextSecondary)
            }
        }
    }
}

// ─── Alert Verbosity Card ─────────────────────────────────────────────────

/**
 * Radio-style selectable card for choosing the obstacle alert verbosity level.
 * Reuses the same visual style as [CameraSourceCard].
 */
@Composable
fun AlertVerbosityCard(title: String, desc: String, selected: Boolean, onSelect: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) CyanAccent.copy(alpha = 0.08f) else DarkCardVariant
        ),
        onClick = onSelect
    ) {
        Row(
            modifier = Modifier
                .border(
                    1.dp,
                    if (selected) CyanAccent.copy(alpha = 0.3f) else DarkBorder,
                    RoundedCornerShape(14.dp)
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(
                    selectedColor = CyanAccent,
                    unselectedColor = TextSecondary
                )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = TextWhite)
                Text(desc, fontSize = 12.sp, color = TextSecondary)
            }
        }
    }
}

// ─── Status Screen ────────────────────────────────────────────────────────────

@Composable
fun StatusContent() {
    val context = LocalContext.current

    var refreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            refreshKey++
        }
    }

    // ── Battery ──────────────────────────────────────────────────────────────
    val batteryIntent = remember(refreshKey) {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }
    val batteryLevel = remember(refreshKey) {
        batteryIntent?.let {
            val level = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) (level * 100f / scale).toInt() else -1
        } ?: -1
    }
    val batteryStatusText = remember(refreshKey) {
        when (batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }
    }
    val batteryTempC = remember(refreshKey) {
        batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            ?.takeIf { it >= 0 }?.let { "%.1f °C".format(it / 10f) }
    }
    val batteryPlugged = remember(refreshKey) {
        when (batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> null
        }
    }

    // ── Memory ───────────────────────────────────────────────────────────────
    val memInfo = remember(refreshKey) {
        ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }
    }

    // ── Storage ──────────────────────────────────────────────────────────────
    val storageStat = remember(refreshKey) { StatFs(Environment.getDataDirectory().path) }
    val storageTotal = remember(refreshKey) { storageStat.blockCountLong * storageStat.blockSizeLong }
    val storageFree = remember(refreshKey) { storageStat.availableBlocksLong * storageStat.blockSizeLong }

    // ── Network ──────────────────────────────────────────────────────────────
    val connectivityManager = remember { context.getSystemService(ConnectivityManager::class.java) }
    val networkCaps = remember(refreshKey) {
        connectivityManager.activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
    }
    val networkType = remember(refreshKey) {
        when {
            networkCaps == null -> "No Connection"
            networkCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            networkCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            networkCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
    }
    val hasInternet = remember(refreshKey) {
        networkCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                networkCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    // ── VisionEngine service ──────────────────────────────────────────────────
    val isEngineRunning = remember(refreshKey) { VisionEngineService.isRunning }

    // ── Permissions ──────────────────────────────────────────────────────────
    val appDetailsIntent = remember {
        Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    }
    val isBatteryOptExempt = remember(refreshKey) {
        context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName)
    }
    val isAccessibilityEnabled = remember(refreshKey) {
        (AndroidSettings.Secure.getString(
            context.contentResolver,
            AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: "").contains(context.packageName, ignoreCase = true)
    }

    data class PermEntry(val label: String, val granted: Boolean, val enableIntent: Intent)

    val permissions = remember(refreshKey, isBatteryOptExempt, isAccessibilityEnabled) {
        val check = { p: String ->
            ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        }
        buildList {
            add(PermEntry("Camera", check(Manifest.permission.CAMERA), appDetailsIntent))
            add(PermEntry("Microphone", check(Manifest.permission.RECORD_AUDIO), appDetailsIntent))
            add(PermEntry("Location", check(Manifest.permission.ACCESS_FINE_LOCATION), appDetailsIntent))
            add(PermEntry("Send SMS", check(Manifest.permission.SEND_SMS), appDetailsIntent))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermEntry(
                        "Notifications",
                        check(Manifest.permission.POST_NOTIFICATIONS),
                        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .apply { putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName) }
                    )
                )
            }
            add(
                PermEntry(
                    "Battery Optimization",
                    isBatteryOptExempt,
                    Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            )
            add(
                PermEntry(
                    "Accessibility Service",
                    isAccessibilityEnabled,
                    Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                )
            )
        }
    }

    // ── UI ────────────────────────────────────────────────────────────────────
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // System Status
        item { StatusSectionHeader("System Status") }

        item {
            StatusCard("Battery") {
                StatRow(
                    "Level",
                    if (batteryLevel >= 0) "$batteryLevel%" else "—",
                    if (batteryLevel > 20) StatusGreen else StatusRed
                )
                StatRow("Status", batteryStatusText)
                if (batteryTempC != null) StatRow("Temperature", batteryTempC)
                if (batteryPlugged != null) StatRow("Charging Via", batteryPlugged)
            }
        }

        item {
            StatusCard("Memory (RAM)") {
                StatRow("Used", formatBytes(memInfo.totalMem - memInfo.availMem))
                StatRow("Available", formatBytes(memInfo.availMem))
                StatRow("Total", formatBytes(memInfo.totalMem))
            }
        }

        item {
            StatusCard("Internal Storage") {
                StatRow("Used", formatBytes(storageTotal - storageFree))
                StatRow("Free", formatBytes(storageFree))
                StatRow("Total", formatBytes(storageTotal))
            }
        }

        item {
            StatusCard("Network") {
                StatRow(
                    "Connection", networkType,
                    if (networkType != "No Connection") StatusGreen else StatusRed
                )
                StatRow(
                    "Internet",
                    if (hasInternet) "Available" else "Not Available",
                    if (hasInternet) StatusGreen else StatusRed
                )
            }
        }

        // App Services
        item {
            Spacer(modifier = Modifier.height(4.dp))
            StatusSectionHeader("App Services")
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                if (isEngineRunning) StatusGreen else StatusRed,
                                CircleShape
                            )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "VisionEngine Service",
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            if (isEngineRunning) "Running" else "Stopped",
                            fontSize = 12.sp,
                            color = if (isEngineRunning) StatusGreen else TextSecondary
                        )
                    }
                }
            }
        }

        // Permissions
        item {
            Spacer(modifier = Modifier.height(4.dp))
            StatusSectionHeader("Permissions")
        }
        permissions.forEach { perm ->
            item(key = perm.label) {
                PermissionRow(
                    label = perm.label,
                    granted = perm.granted,
                    enableIntent = if (!perm.granted) perm.enableIntent else null
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return "%.1f GB".format(gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return "%.0f MB".format(mb)
    return "$bytes B"
}

@Composable
private fun StatusSectionHeader(title: String) {
    Text(
        title,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        color = TextWhite
    )
}

@Composable
private fun StatusCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, color = TextWhite, fontSize = 14.sp)
            HorizontalDivider(color = DarkBorder.copy(alpha = 0.5f), thickness = 0.5.dp)
            content()
        }
    }
}

@Composable
private fun StatRow(label: String, value: String, valueColor: Color = TextSecondary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = TextSecondary)
        Text(value, fontSize = 13.sp, color = valueColor, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, enableIntent: Intent?) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Cancel,
                contentDescription = null,
                tint = if (granted) StatusGreen else StatusRed,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                label,
                fontSize = 14.sp,
                color = TextWhite,
                modifier = Modifier.weight(1f)
            )
            if (!granted && enableIntent != null) {
                TextButton(
                    onClick = { context.startActivity(enableIntent) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Enable", color = CyanAccent, fontSize = 12.sp)
                }
            } else {
                Text(
                    if (granted) "Granted" else "Denied",
                    color = if (granted) StatusGreen else StatusRed,
                    fontSize = 12.sp
                )
            }
        }
    }
}

// ─── Voice Command Parser ─────────────────────────────────────────────────────

/**
 * Parses a free-form lowercased voice [command] and triggers the matching navigation
 * action. Recognised intents:
 *
 * | Phrase pattern                              | Action                                  |
 * |---------------------------------------------|-----------------------------------------|
 * | "i need to go to {place}"                   | GPS navigation to a hard-coded Kochi landmark OR a saved location from [databaseHelper] |
 * | "enable ocr" / "start ocr" / "ocr detection" | Opens OCR screen                        |
 * | "enable obstacle" / "object detection" etc. | Opens Obstacle Detection screen         |
 * | "enable gps" / "navigation" etc.            | Opens GPS Navigation (no destination)   |
 * | "enable camera" / "monitor camera"          | Opens Camera Stream screen              |
 * | anything else                               | Speaks an error / hint message          |
 *
 * The built-in Kochi location map is a local lookup table; if the queried destination
 * is not found there, the function falls back to [databaseHelper.findLocationByQuery].
 *
 * @param command                     Lowercased speech recognition transcript.
 * @param context                     Used for TTS feedback via [speakText].
 * @param databaseHelper              Provides access to the saved-locations SQLite database.
 * @param onNavigateToObstacleDetection Navigation callback for obstacle detection.
 * @param onNavigateToOCR             Navigation callback for OCR.
 * @param onNavigateToGPS             Navigation callback forwarding `(LatLng?, enableOCR, enableObstacle)`.
 * @param onNavigateToCamera          Navigation callback for camera stream.
 */
fun processVoiceCommand(
    command: String,
    context: android.content.Context,
    databaseHelper: LocationDatabaseHelper,
    onNavigateToObstacleDetection: () -> Unit,
    onNavigateToOCR: () -> Unit,
    onNavigateToGPS: (LatLng?, Boolean, Boolean) -> Unit,
    onNavigateToCamera: () -> Unit
) {
    when {
        command.contains("i need to go to") -> {
            val destinationQuery = command.substringAfter("i need to go to").trim()

            val keralaLocations = mapOf(
                "kaloor" to LatLng(9.9816, 76.2999),
                "vytila" to LatLng(9.9902, 76.3113),
                "mg road" to LatLng(9.9831, 76.2847),
                "ernakulam" to LatLng(9.9702, 76.2761),
                "ernakulam south" to LatLng(9.9702, 76.2761),
                "ernakulam north" to LatLng(9.9882, 76.3055),
                "kochi" to LatLng(9.9312, 76.2673),
                "fort kochi" to LatLng(9.9656, 76.2413),
                "maradu" to LatLng(9.9594, 76.3293),
                "tripunithura" to LatLng(9.9402, 76.3529),
                "kalamassery" to LatLng(10.0445, 76.3223)
            )

            keralaLocations[destinationQuery.lowercase()]?.let { latLng ->
                speakText("Navigating to $destinationQuery", context)
                onNavigateToGPS(latLng, true, true)
                return
            }

            val savedLocation = databaseHelper.findLocationByQuery(destinationQuery)
            if (savedLocation != null) {
                speakText("Navigating to ${savedLocation.name}", context)
                val destination = LatLng(savedLocation.latitude, savedLocation.longitude)
                onNavigateToGPS(destination, true, true)
                return
            }

            speakText("Location '$destinationQuery' not found. Please add it in Add Location or try: kaloor, vytila, mg road, ernakulam", context)
        }

        command.contains("enable ocr") || command.contains("start ocr") || command.contains("ocr detection") -> {
            speakText("Opening OCR Detection", context)
            onNavigateToOCR()
        }
        command.contains("enable obstacle") || command.contains("start obstacle") || command.contains("obstacle detection") ||
        command.contains("enable object") || command.contains("start object") || command.contains("object detection") -> {
            speakText("Opening Obstacle Detection", context)
            onNavigateToObstacleDetection()
        }
        command.contains("enable gps") || command.contains("start gps") || command.contains("navigation") -> {
            speakText("Opening GPS Navigation", context)
            onNavigateToGPS(null, false, false)
        }
        command.contains("enable camera") || command.contains("start camera") || command.contains("monitor camera") -> {
            speakText("Opening Camera Monitor", context)
            onNavigateToCamera()
        }
        else -> {
            speakText("Command not recognized. Please say: \"I need to go to [place]\", Enable OCR, Enable obstacle detection, Enable GPS, or Enable camera", context)
        }
    }
}
