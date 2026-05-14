package com.example.visionmate

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.telephony.SmsManager
import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.visionmate.ui.theme.CyanAccent
import com.example.visionmate.ui.theme.DarkBackground
import com.example.visionmate.data.*
import com.example.visionmate.navigation.Screen
import com.example.visionmate.screens.AddLocationScreen
import com.example.visionmate.screens.CameraStreamScreen
import com.example.visionmate.screens.GPSNavigationScreen
import com.example.visionmate.screens.HomeScreen
import com.example.visionmate.screens.LoginScreen
import com.example.visionmate.screens.ObstacleDetectionScreen
import com.example.visionmate.screens.OCRTextRecognitionScreen
import com.example.visionmate.screens.OnboardingScreen
import com.example.visionmate.screens.ProfileScreen
import com.example.visionmate.screens.RegisterScreen
import com.example.visionmate.data.AlertVerbosity
import com.example.visionmate.screens.CameraSource
import com.example.visionmate.screens.GlobalSettingsState
import com.example.visionmate.screens.SosScreen
import com.example.visionmate.service.VisionEngineService
import com.example.visionmate.service.VisionMode
import com.example.visionmate.ui.theme.VisionmateTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Application entry point and single [ComponentActivity] for VisionMate.
 *
 * Responsibilities:
 * - Initialises the Room database ([AppDatabase]), [UserRepository], and [AuthRepository].
 * - Hosts the Compose content tree wrapped in [VisionmateTheme].
 * - Manages a **manual back-stack** (`mutableStateListOf<Screen>`) to navigate between
 *   screens without Jetpack Navigation.
 * - Intercepts **hardware volume key events** to trigger SOS (volume-up long-press)
 *   or toggle navigation OCR mode (volume-down long-press).
 * - Owns the **SOS overlay** state so it can be activated from a key event regardless
 *   of which composable is currently on screen.
 */
class MainActivity : ComponentActivity() {

    private lateinit var database: AppDatabase
    private lateinit var userRepository: UserRepository
    private lateinit var authRepository: AuthRepository

    // ── Vision Engine Service binding ─────────────────────────────────────────

    private var visionService: VisionEngineService? = null
    private var serviceBound by mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val engineBinder = binder as VisionEngineService.VisionEngineBinder
            visionService = engineBinder.getService()
            serviceBound = true
            // Pass current user to service
            authRepository.currentUser.value?.let { visionService?.setCurrentUser(it) }
            // Sync persisted camera source and mark activity as foreground
            visionService?.setCameraSource(GlobalSettingsState.settings.cameraSource)
            visionService?.setForegroundCameraActive(true)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            visionService = null
            serviceBound = false
        }
    }

    // ── SOS state (observed from service when bound, fallback to local) ───────

    private var showSosOverlay by mutableStateOf(false)
    private var volumeUpLongPressed = false
    private var volumeDownLongPressed = false
    private var sosSmsSentTo by mutableStateOf<String?>(null)
    private var sosSmsFail by mutableStateOf<String?>(null)
    /**
     * Incremented every time a background voice command sets a navigation destination
     * (via [onNewIntent] or [onResume]). Compose observes this via [LaunchedEffect] to
     * consume [com.example.visionmate.service.EngineState.pendingDestination] and open
     * the GPS navigation screen regardless of whether the engine mode actually changed.
     */
    private var navigateToGpsSignal by mutableStateOf(0)

    private val smsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            authRepository.currentUser.value?.let { user ->
                sendSosSms(user)
            }
        } else {
            sosSmsFail = "SMS permission denied"
            showSosOverlay = true
        }
    }

    // Requests the runtime permissions that the foreground service needs.
    // On Android 14+, startForeground() with typed service types requires the matching
    // runtime permissions to already be granted, or it throws SecurityException.
    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Start the service regardless of which were granted.
        // VisionEngineService selects foreground service types only for
        // permissions that are actually granted, to avoid SecurityException.
        startVisionEngineService()
    }

    /**
     * Initialises dependencies and sets the root Compose content.
     *
     * Steps:
     * 1. Creates the Room database and repositories.
     * 2. Calls [setContent] with [VisionmateTheme].
     * 3. A [LaunchedEffect] calls [AuthRepository.restoreSession];
     *    if a session is found the back-stack starts at [Screen.Home],
     *    otherwise at [Screen.Login].
     * 4. A [BackHandler] pops the back-stack, or dismisses the SOS overlay, or
     *    moves the app to the background when the stack is empty.
     * 5. Routes the top of the back-stack to the appropriate screen composable.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        database = AppDatabase.getDatabase(this, CoroutineScope(Dispatchers.IO))
        userRepository = UserRepository(database.userDao())
        authRepository = AuthRepository(userRepository, this)

        // Restore persisted camera source before the service or UI reads it
        val prefsRestore = getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
        val savedSourceName = prefsRestore.getString("camera_source", CameraSource.ESP32_CAMERA.name)
        GlobalSettingsState.updateCameraSource(
            try { CameraSource.valueOf(savedSourceName ?: CameraSource.ESP32_CAMERA.name) }
            catch (e: IllegalArgumentException) { CameraSource.ESP32_CAMERA }
        )
        // Restore persisted alert verbosity
        val savedVerbosity = prefsRestore.getString("alert_verbosity", AlertVerbosity.NORMAL.name)
        GlobalSettingsState.updateAlertVerbosity(
            try { AlertVerbosity.valueOf(savedVerbosity ?: AlertVerbosity.NORMAL.name) }
            catch (e: IllegalArgumentException) { AlertVerbosity.NORMAL }
        )

        // Request runtime permissions needed by the foreground service, then start it.
        // On Android 14+, startForeground() requires camera/mic/location grants.
        ensurePermissionsThenStartService()

        // If launched via SOS action (from service), show overlay immediately
        if (intent?.action == "com.example.visionmate.ACTION_SOS") {
            showSosOverlay = true
        }

        setContent {
            VisionmateTheme {
                val backStack = remember { mutableStateListOf<Screen>() }
                var sessionLoaded by remember { mutableStateOf(false) }

                val currentUser by authRepository.currentUser.collectAsState()

                // Keep service's user reference in sync
                LaunchedEffect(currentUser) {
                    visionService?.setCurrentUser(currentUser)
                }

                // Observe engine SOS state when service is bound
                val engineState = visionService?.engineState?.collectAsState()

                // Gate MobileCameraViewer: only bind CameraX after the service-side camera
                // has fully released. Uses produceState (not ?.collectAsState) so the number
                // of @Composable calls is stable regardless of whether the service is bound.
                val foregroundCameraReady by produceState(initialValue = true, key1 = serviceBound) {
                    val flow = visionService?.foregroundCameraReady
                    if (flow != null) {
                        flow.collect { value = it }
                    }
                    // If service not yet bound, leave value = true (no gate needed)
                }
                LaunchedEffect(engineState?.value?.sosActive) {
                    val state = engineState?.value ?: return@LaunchedEffect
                    if (state.sosActive) {
                        showSosOverlay = true
                        sosSmsSentTo = state.sosSmsSentTo
                        sosSmsFail = state.sosSmsFail
                    }
                }

                // Persist camera source on every change (Phase 0)
                LaunchedEffect(GlobalSettingsState.settings.cameraSource) {
                    getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("camera_source", GlobalSettingsState.settings.cameraSource.name)
                        .apply()
                    visionService?.setCameraSource(GlobalSettingsState.settings.cameraSource)
                }

                // Persist alert verbosity on every change
                LaunchedEffect(GlobalSettingsState.settings.alertVerbosity) {
                    getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("alert_verbosity", GlobalSettingsState.settings.alertVerbosity.name)
                        .apply()
                }

                var navigationDestination by remember { mutableStateOf<LatLng?>(null) }
                var enableOCR by remember { mutableStateOf(false) }
                var enableObstacle by remember { mutableStateOf(false) }

                // Auto-navigate to the correct screen when a background voice command
                // changes the engine mode (Phase 4)
                val engineMode = engineState?.value?.currentMode
                LaunchedEffect(engineMode, serviceBound, sessionLoaded) {
                    if (!serviceBound || !sessionLoaded) return@LaunchedEffect
                    val mode = engineMode ?: return@LaunchedEffect
                    val currentTop = backStack.lastOrNull()
                    // Only act when the user is logged in (not on Login/Register)
                    if (currentTop == null ||
                        currentTop == Screen.Login ||
                        currentTop == Screen.Register ||
                        currentTop == Screen.Onboarding) return@LaunchedEffect
                    when (mode) {
                        VisionMode.OBSTACLE_DETECTION -> {
                            if (currentTop != Screen.ObstacleDetection) {
                                backStack.add(Screen.ObstacleDetection)
                            }
                        }
                        VisionMode.OCR_TEXT_RECOGNITION -> {
                            if (currentTop != Screen.OCRTextRecognition) {
                                backStack.add(Screen.OCRTextRecognition)
                            }
                        }
                        VisionMode.GPS_NAVIGATION -> {
                            if (currentTop != Screen.GPSNavigation) {
                                val pending = visionService?.engineState?.value?.pendingDestination
                                if (pending != null) {
                                    navigationDestination = pending
                                    enableOCR = true
                                    enableObstacle = true
                                    visionService?.clearNavigationDestination()
                                }
                                backStack.add(Screen.GPSNavigation)
                            }
                        }
                        VisionMode.IDLE -> { /* no forced navigation */ }
                    }
                }

                // Dedicated LaunchedEffect for consuming a navigation destination set by a
                // background voice command.  Uses navigateToGpsSignal as a key so it fires
                // even when the engine mode did NOT change (GPS_NAVIGATION → GPS_NAVIGATION),
                // which the mode-based LaunchedEffect above would miss.
                LaunchedEffect(navigateToGpsSignal, serviceBound, sessionLoaded) {
                    if (navigateToGpsSignal == 0 || !serviceBound || !sessionLoaded) return@LaunchedEffect
                    val currentTop = backStack.lastOrNull()
                    if (currentTop == Screen.Login ||
                        currentTop == Screen.Register ||
                        currentTop == Screen.Onboarding) return@LaunchedEffect
                    val pending = visionService?.engineState?.value?.pendingDestination
                        ?: return@LaunchedEffect
                    navigationDestination = pending
                    enableOCR = true
                    enableObstacle = true
                    visionService?.clearNavigationDestination()
                    if (currentTop != Screen.GPSNavigation) {
                        backStack.add(Screen.GPSNavigation)
                    }
                }

                LaunchedEffect(Unit) {
                    authRepository.restoreSession()
                    if (authRepository.currentUser.value != null) {
                        backStack.add(Screen.Home)
                    } else {
                        backStack.add(Screen.Login)
                    }
                    sessionLoaded = true
                }

                BackHandler(enabled = sessionLoaded) {
                    when {
                        showSosOverlay -> {
                            showSosOverlay = false
                            sosSmsSentTo = null
                            sosSmsFail = null
                            visionService?.dismissSos()
                        }
                        backStack.size > 1 -> backStack.removeLast()
                        else -> moveTaskToBack(true)
                    }
                }

                if (!sessionLoaded) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(DarkBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = CyanAccent)
                    }
                } else {
                    val currentScreen = backStack.lastOrNull() ?: Screen.Login

                    if (showSosOverlay) {
                        SosScreen(
                            emergencyContactName = currentUser?.emergencyContactName,
                            emergencyContactPhone = currentUser?.emergencyContactPhone,
                            emergencyContactAddress = currentUser?.emergencyContactAddress,
                            medicalConditions = currentUser?.medicalConditions,
                            userName = currentUser?.name ?: "User",
                            smsSentTo = sosSmsSentTo,
                            smsFailReason = sosSmsFail,
                            onDismiss = {
                                showSosOverlay = false
                                sosSmsSentTo = null
                                sosSmsFail = null
                                visionService?.dismissSos()
                            }
                        )
                    } else {
                        when (currentScreen) {
                            Screen.Login -> {
                                LoginScreen(
                                    authRepository = authRepository,
                                    onLoginSuccess = { user ->
                                        if (user.hasCompletedProfile) {
                                            // Check if onboarding is completed
                                            val prefs = getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
                                            val onboardingDone = prefs.getBoolean("onboarding_completed", false)
                                            backStack.clear()
                                            if (onboardingDone) {
                                                backStack.add(Screen.Home)
                                            } else {
                                                backStack.add(Screen.Onboarding)
                                            }
                                        } else {
                                            backStack.clear()
                                            backStack.add(Screen.Login)
                                            backStack.add(Screen.ProfileSetup)
                                        }
                                    },
                                    onNavigateToRegister = { backStack.add(Screen.Register) }
                                )
                            }
                            Screen.Register -> {
                                RegisterScreen(
                                    authRepository = authRepository,
                                    onRegisterSuccess = {
                                        backStack.clear()
                                        backStack.add(Screen.Login)
                                    },
                                    onNavigateToLogin = {
                                        backStack.clear()
                                        backStack.add(Screen.Login)
                                    }
                                )
                            }
                            Screen.Onboarding -> {
                                OnboardingScreen(
                                    onComplete = {
                                        val prefs = getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
                                        prefs.edit().putBoolean("onboarding_completed", true).apply()
                                        backStack.clear()
                                        backStack.add(Screen.Home)
                                    }
                                )
                            }
                            Screen.Home -> {
                                HomeScreen(
                                    onLogout = {
                                        authRepository.logout()
                                        backStack.clear()
                                        backStack.add(Screen.Login)
                                    },
                                    onNavigateToCamera = { backStack.add(Screen.CameraStream) },
                                    onNavigateToObstacleDetection = {
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.OBSTACLE_DETECTION)
                                        backStack.add(Screen.ObstacleDetection)
                                    },
                                    onNavigateToOCR = {
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.OCR_TEXT_RECOGNITION)
                                        backStack.add(Screen.OCRTextRecognition)
                                    },
                                    onNavigateToGPS = { destination, ocrEnabled, obstacleEnabled ->
                                        navigationDestination = destination
                                        enableOCR = ocrEnabled
                                        enableObstacle = obstacleEnabled
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.GPS_NAVIGATION)
                                        backStack.add(Screen.GPSNavigation)
                                    },
                                    onNavigateToAddLocation = { backStack.add(Screen.AddLocation) },
                                    currentUser = currentUser,
                                    onNavigateToProfile = { backStack.add(Screen.Profile) }
                                )
                            }
                            Screen.ProfileSetup -> {
                                val user = currentUser
                                if (user != null) {
                                    ProfileScreen(
                                        currentUser = user,
                                        userRepository = userRepository,
                                        authRepository = authRepository,
                                        isFirstTimeSetup = true,
                                        onBackClick = { backStack.removeLast() },
                                        onSaveSuccess = {
                                            backStack.clear()
                                            backStack.add(Screen.Onboarding)
                                        }
                                    )
                                } else {
                                    LaunchedEffect(Unit) {
                                        backStack.clear()
                                        backStack.add(Screen.Login)
                                    }
                                }
                            }
                            Screen.Profile -> {
                                val user = currentUser
                                if (user != null) {
                                    ProfileScreen(
                                        currentUser = user,
                                        userRepository = userRepository,
                                        authRepository = authRepository,
                                        onBackClick = { backStack.removeLast() }
                                    )
                                } else {
                                    LaunchedEffect(Unit) {
                                        backStack.clear()
                                        backStack.add(Screen.Login)
                                    }
                                }
                            }
                            Screen.CameraStream -> {
                                CameraStreamScreen(
                                    onBackClick = { backStack.removeLast() },
                                    cameraReady = foregroundCameraReady
                                )
                            }
                            Screen.ObstacleDetection -> {
                                ObstacleDetectionScreen(
                                    onBackClick = {
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.IDLE)
                                        backStack.removeLast()
                                    },
                                    cameraReady = foregroundCameraReady
                                )
                            }
                            Screen.OCRTextRecognition -> {
                                OCRTextRecognitionScreen(
                                    onBackClick = {
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.IDLE)
                                        backStack.removeLast()
                                    },
                                    cameraReady = foregroundCameraReady
                                )
                            }
                            Screen.GPSNavigation -> {
                                GPSNavigationScreen(
                                    onBackClick = {
                                        navigationDestination = null
                                        enableOCR = false
                                        enableObstacle = false
                                        visionService?.setMode(com.example.visionmate.service.VisionMode.IDLE)
                                        backStack.removeLast()
                                    },
                                    initialDestination = navigationDestination,
                                    initialEnableOCR = enableOCR,
                                    initialEnableObstacle = enableObstacle,
                                    cameraReady = foregroundCameraReady
                                )
                            }
                            Screen.AddLocation -> {
                                AddLocationScreen(
                                    onBackClick = { backStack.removeLast() },
                                    onLocationAdded = { }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "com.example.visionmate.ACTION_SOS") {
            showSosOverlay = true
        }
        if (intent.action == "com.example.visionmate.ACTION_NAVIGATE") {
            // Activity was already running (SINGLE_TOP) — signal Compose to consume the
            // pending destination that the background voice command stored in EngineState.
            navigateToGpsSignal++
        }
    }

    override fun onResume() {
        super.onResume()
        visionService?.setCameraSource(GlobalSettingsState.settings.cameraSource)
        visionService?.setForegroundCameraActive(true)
        // If a background voice command stored a navigation destination while the Activity
        // was stopped (REORDER_TO_FRONT path — onNewIntent is NOT called in this case),
        // increment the signal so the Compose LaunchedEffect fires on resume.
        if (visionService?.engineState?.value?.pendingDestination != null) {
            navigateToGpsSignal++
        }
    }

    override fun onStop() {
        super.onStop()
        visionService?.setForegroundCameraActive(false)
    }

    override fun onDestroy() {
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        super.onDestroy()
    }

    private fun startVisionEngineService() {
        val intent = Intent(this, VisionEngineService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun ensurePermissionsThenStartService() {
        val missing = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) missing += Manifest.permission.CAMERA
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) missing += Manifest.permission.RECORD_AUDIO
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) missing += Manifest.permission.ACCESS_FINE_LOCATION
        if (missing.isEmpty()) {
            startVisionEngineService()
        } else {
            runtimePermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    // Volume key handling kept as fallback (when Accessibility Service is not enabled)
    // When the AccessibilityService is active, it handles volume-up long-press globally.

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            event?.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            volumeUpLongPressed = true
            // Delegate to service if bound, else use local SOS
            if (serviceBound && visionService != null) {
                visionService?.triggerSos()
            } else {
                triggerSos()
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volumeDownLongPressed = true
            com.example.visionmate.screens.GlobalSettingsState.toggleControlMode()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (!volumeUpLongPressed) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            }
            volumeUpLongPressed = false
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (!volumeDownLongPressed) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            }
            volumeDownLongPressed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    // Fallback SOS (used when service is not yet bound)
    private fun triggerSos() {
        sosSmsSentTo = null
        sosSmsFail = null
        val user = authRepository.currentUser.value
        if (user != null) {
            val phone = user.emergencyContactPhone
            if (!phone.isNullOrBlank()) {
                val hasSmsPermission = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.SEND_SMS
                ) == PackageManager.PERMISSION_GRANTED
                if (hasSmsPermission) {
                    sendSosSms(user)
                } else {
                    smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                    return
                }
            } else {
                sosSmsFail = "No emergency contact phone set"
            }
        }
        showSosOverlay = true
    }

    private fun sendSosSms(user: User) {
        val phone = user.emergencyContactPhone ?: return
        val locationStr = getBestLastLocation()
        val conditions = if (!user.medicalConditions.isNullOrBlank()) " Medical: ${user.medicalConditions}." else ""
        val message = "\uD83C\uDD98 SOS! ${user.name} needs help!$locationStr$conditions Please respond immediately."
        return try {
            @Suppress("DEPRECATION")
            val smsManager: SmsManager = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                getSystemService(SmsManager::class.java)
            } else {
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(message)
            smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
            sosSmsSentTo = phone
            showSosOverlay = true
        } catch (e: Exception) {
            sosSmsFail = e.message ?: "Send failed"
            showSosOverlay = true
        }
    }

    private fun getBestLastLocation(): String {
        return try {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!hasFine && !hasCoarse) return ""

            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            val location: Location? = providers
                .filter { lm.isProviderEnabled(it) }
                .mapNotNull { lm.getLastKnownLocation(it) }
                .maxByOrNull { it.time }

            if (location != null) {
                " Location: https://maps.google.com/?q=${location.latitude},${location.longitude}."
            } else ""
        } catch (e: Exception) {
            ""
        }
    }
}