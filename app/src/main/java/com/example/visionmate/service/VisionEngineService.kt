package com.example.visionmate.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.visionmate.MainActivity
import com.example.visionmate.R
import com.example.visionmate.data.AlertThrottleManager
import com.example.visionmate.data.CustomObjectDetectorHelper
import com.example.visionmate.data.LocationDatabaseHelper
import com.example.visionmate.data.User
import com.example.visionmate.screens.CameraSource
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.*

/** Operational modes for the Vision Engine. */
enum class VisionMode {
    IDLE,
    OBSTACLE_DETECTION,
    OCR_TEXT_RECOGNITION,
    GPS_NAVIGATION
}

/** Observable snapshot of the engine's current state. */
data class EngineState(
    val currentMode: VisionMode = VisionMode.IDLE,
    val isConnectedToEsp32: Boolean = false,
    val isProcessing: Boolean = false,
    val isSpeaking: Boolean = false,
    val lastDetectionResults: List<CustomObjectDetectorHelper.DetectionResult> = emptyList(),
    val recognizedText: String = "",
    val sosActive: Boolean = false,
    val sosSmsSentTo: String? = null,
    val sosSmsFail: String? = null,
    val pendingDestination: LatLng? = null,
    val pendingDestinationName: String? = null
)

/**
 * The central "Vision Engine" Foreground Service that owns all long-running work:
 * ESP32 camera stream, ML Kit inference, TTS, SOS, and hardware control sessions.
 *
 * The Compose UI binds to this service via [VisionEngineBinder] and observes
 * [engineState] to display the current status. When the user swipes the app away,
 * the service continues running until explicitly stopped via the notification's
 * "Stop VisionMate" action.
 */
class VisionEngineService : Service() {

    companion object {
        private const val TAG = "VisionEngineService"
        private const val CHANNEL_ID = "visionmate_engine"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "com.example.visionmate.ACTION_STOP"
        private const val SOS_NOTIFICATION_ID = 2
        private const val SOS_CHANNEL_ID = "visionmate_sos"

        /**
         * Invoked by [VoiceInputActivity] when speech recognition produces a result.
         * Set by [activateVoiceCommand] before launching the activity; cleared after use.
         */
        var voiceResultCallback: ((String) -> Unit)? = null

        /**
         * Invoked by [VoiceInputActivity] when speech recognition fails.
         * Set by [activateVoiceCommand] before launching the activity; cleared after use.
         */
        var voiceErrorCallback: (() -> Unit)? = null

        /** True while the service is running; read by StatusContent to display service state. */
        @Volatile var isRunning = false
    }

    // ── Binder ────────────────────────────────────────────────────────────────

    inner class VisionEngineBinder : Binder() {
        fun getService(): VisionEngineService = this@VisionEngineService
    }

    private val binder = VisionEngineBinder()

    override fun onBind(intent: Intent?): IBinder = binder

    // ── State ─────────────────────────────────────────────────────────────────

    private val _engineState = MutableStateFlow(EngineState())
    /** Observable engine state for bound UI clients. */
    val engineState: StateFlow<EngineState> = _engineState

    // ── Core components ───────────────────────────────────────────────────────

    val espStreamManager = EspStreamManager()
    private lateinit var obstacleDetector: CustomObjectDetectorHelper
    private val alertThrottleManager = AlertThrottleManager()
    private lateinit var locationDbHelper: LocationDatabaseHelper
    private lateinit var ocrProcessor: OcrProcessor

    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    // ── Service camera capture (mobile camera, used when UI screen is not yet visible) ──

    private val serviceCameraCapture = ServiceCameraCapture()
    private var cameraSource: CameraSource = CameraSource.ESP32_CAMERA
    private var isForegroundCameraActive = false
    private var backgroundCameraStartJob: Job? = null
    private var foregroundCameraReadyJob: Job? = null

    // True when the service-side camera has fully released and the UI CameraX binding may start.
    private val _foregroundCameraReady = MutableStateFlow(true)
    val foregroundCameraReady: StateFlow<Boolean> = _foregroundCameraReady


    // ── Locks ─────────────────────────────────────────────────────────────────

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    // ── Coroutines ────────────────────────────────────────────────────────────

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var processingJob: Job? = null

    // ── User reference (set by bound Activity) ────────────────────────────────

    private var currentUser: User? = null

    fun setCurrentUser(user: User?) {
        currentUser = user
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        Log.d(TAG, "Service created")

        // Register with AccessibilityService
        VisionMateAccessibilityService.engineService = this

        createNotificationChannel()
        createSosNotificationChannel()
        obstacleDetector = CustomObjectDetectorHelper(this)
        ocrProcessor = OcrProcessor()

        // Initialize TTS
        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.US
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "obstacle_last" || utteranceId == "ocr_utterance") {
                            _engineState.update { it.copy(isSpeaking = false) }
                        }
                    }
                    override fun onError(utteranceId: String?) {
                        _engineState.update { it.copy(isSpeaking = false) }
                    }
                })
                ttsReady = true
                Log.d(TAG, "TTS initialized")
            }
        }

        locationDbHelper = LocationDatabaseHelper(this)

        // Acquire WakeLock
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VisionMate::VisionEngine").apply {
            acquire()
        }

        // Acquire Wi-Fi lock (LOW_LATENCY available since API 29, which is our minSdk)
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "VisionMate::WifiLock").apply {
            acquire()
        }

        // Observe ESP32 connection state
        serviceScope.launch {
            espStreamManager.isConnected.collect { connected ->
                _engineState.update { it.copy(isConnectedToEsp32 = connected) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Log.d(TAG, "Stop action received")
            stopEngine()
            return START_NOT_STICKY
        }

        // Start as a foreground service — only include service types for which runtime
        // permissions are actually granted, to avoid SecurityException on Android 14+.
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = 0
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (serviceType == 0) {
                // No typed permissions granted — stop gracefully rather than crash
                stopSelf()
                return START_NOT_STICKY
            }
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        Log.d(TAG, "Foreground service started")
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        Log.d(TAG, "Service destroying")
        stopEngine()
        super.onDestroy()
    }

    private fun stopEngine() {
        VisionMateAccessibilityService.engineService = null
        processingJob?.cancel()
        backgroundCameraStartJob?.cancel()
        foregroundCameraReadyJob?.cancel()
        espStreamManager.stop()
        serviceCameraCapture.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
        obstacleDetector.close()
        ocrProcessor.close()
        if (::locationDbHelper.isInitialized) locationDbHelper.close()
        // Clear static callbacks to prevent stale references after service restart.
        voiceResultCallback = null
        voiceErrorCallback = null

        wakeLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }

        serviceScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ── Public control methods ────────────────────────────────────────────────

    /** Sets the active vision mode and starts/stops processing accordingly. */
    fun setMode(mode: VisionMode) {
        val previousMode = _engineState.value.currentMode
        Log.d(TAG, "Mode changed: $previousMode → $mode")
        _engineState.update { it.copy(currentMode = mode) }
        updateNotification()

        // Guard: if the mode hasn't actually changed don't touch the camera/processing
        // pipeline. Without this, a redundant setMode(GPS_NAVIGATION) call — e.g. from a
        // background voice command received while navigation is already active — would
        // invoke stopProcessing() and kill the service camera unnecessarily.
        if (previousMode == mode) return

        if (mode == VisionMode.OBSTACLE_DETECTION || mode == VisionMode.OCR_TEXT_RECOGNITION) {
            startEspStreamAndProcessing()
        } else {
            stopProcessing()
        }
    }

    /** Cycles through modes: IDLE → OBSTACLE → OCR → GPS → IDLE. */
    fun cycleMode() {
        val next = when (_engineState.value.currentMode) {
            VisionMode.IDLE -> VisionMode.OBSTACLE_DETECTION
            VisionMode.OBSTACLE_DETECTION -> VisionMode.OCR_TEXT_RECOGNITION
            VisionMode.OCR_TEXT_RECOGNITION -> VisionMode.GPS_NAVIGATION
            VisionMode.GPS_NAVIGATION -> VisionMode.IDLE
        }
        speak("Switching to ${modeName(next)}", "mode_announce")
        setMode(next)
    }

    /** Starts the ESP32 stream and ML processing loop. */
    fun startProcessing() {
        startEspStreamAndProcessing()
    }

    /** Stops ML processing but keeps the service alive. */
    fun stopProcessing() {
        processingJob?.cancel()
        processingJob = null
        backgroundCameraStartJob?.cancel()
        espStreamManager.stop()
        serviceCameraCapture.stop()
        _engineState.update { it.copy(isProcessing = false) }
    }

    /** Speaks text aloud via the service-owned TTS engine. */
    fun speak(text: String, utteranceId: String = UUID.randomUUID().toString()) {
        if (ttsReady && textToSpeech != null) {
            textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    /** Queues speech (ADD mode) without flushing current speech. */
    fun speakQueued(text: String, utteranceId: String = UUID.randomUUID().toString()) {
        if (ttsReady && textToSpeech != null) {
            textToSpeech?.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
        }
    }

    // ── Camera source + foreground state ──────────────────────────────────────

    /** Updates the active camera source. Called from [MainActivity] when settings change. */
    fun setCameraSource(source: CameraSource) {
        cameraSource = source
    }

    /** Toggles camera source between MOBILE and ESP32, updating both service and UI state. */
    fun toggleCameraSource() {
        val newSource = if (cameraSource == CameraSource.MOBILE_CAMERA)
            CameraSource.ESP32_CAMERA else CameraSource.MOBILE_CAMERA
        setCameraSource(newSource)
        com.example.visionmate.screens.GlobalSettingsState.updateCameraSource(newSource)
        val name = if (newSource == CameraSource.MOBILE_CAMERA) "mobile camera" else "ESP32 camera"
        speak("Switched to $name", "camera_switch")
        Log.d(TAG, "Camera source toggled → $newSource")
    }

    /**
     * Notifies the service whether the Activity is in the foreground.
     *
     * - **active = true** (Activity resumed): stop the service-side camera capture so the
     *   on-screen [com.example.visionmate.components.MobileCameraViewer] can take over.
     * - **active = false** (Activity stopped): start service capture after a short delay
     *   (to survive transient stops like screen rotation) if a camera mode is running.
     */
    fun setForegroundCameraActive(active: Boolean) {
        isForegroundCameraActive = active
        if (active) {
            backgroundCameraStartJob?.cancel()
            foregroundCameraReadyJob?.cancel()
            // Only delay if the service camera was actually running — otherwise there is
            // nothing to wait for and we can let MobileCameraViewer bind immediately.
            if (serviceCameraCapture.isRunning) {
                // Signal NOT ready: block MobileCameraViewer until CameraX finishes unbinding.
                _foregroundCameraReady.value = false
                serviceCameraCapture.stop()
                // CameraX unbindAll() is asynchronous (~400 ms). Wait 800 ms then signal ready.
                foregroundCameraReadyJob = serviceScope.launch {
                    delay(800)
                    _foregroundCameraReady.value = true
                }
            } else {
                // Service camera was not running — no race possible, signal ready immediately.
                serviceCameraCapture.stop() // no-op, but safe
                _foregroundCameraReady.value = true
            }
        } else {
            // Camera slot is being handed to the service — mark not ready for foreground.
            _foregroundCameraReady.value = false
            backgroundCameraStartJob?.cancel()
            foregroundCameraReadyJob?.cancel()
            backgroundCameraStartJob = serviceScope.launch {
                delay(600) // survive transient stops (e.g. screen rotation)
                if (!isForegroundCameraActive) {
                    val mode = _engineState.value.currentMode
                    if (cameraSource == CameraSource.MOBILE_CAMERA &&
                        (mode == VisionMode.OBSTACLE_DETECTION ||
                         mode == VisionMode.OCR_TEXT_RECOGNITION)) {
                        startProcessingForCurrentMode()
                    }
                }
            }
        }
    }

    // ── Navigation destination (set by background voice command) ──────────────

    /** Stores a destination spoken via a background voice command for [MainActivity] to consume. */
    fun setNavigationDestination(name: String, latLng: LatLng) {
        _engineState.update { it.copy(pendingDestination = latLng, pendingDestinationName = name) }
    }

    /** Clears the pending navigation destination after [MainActivity] has consumed it. */
    fun clearNavigationDestination() {
        _engineState.update { it.copy(pendingDestination = null, pendingDestinationName = null) }
    }

    /**
     * Brings [MainActivity] to the foreground and signals it to open the GPS navigation screen.
     * Called after [setNavigationDestination] so the user sees the screen open automatically
     * even when the app is in the background or the screen is off.
     */
    internal fun launchNavigationScreen() {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "com.example.visionmate.ACTION_NAVIGATE"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }

    // ── Voice recognition ────────────────────────────────────────────────────

    /** Launches the transparent [VoiceInputActivity] to capture a spoken command. */
    fun activateVoiceCommand() {
        voiceResultCallback = { command ->
            Log.d(TAG, "Voice command received: $command")
            handleVoiceCommand(command)
        }
        voiceErrorCallback = {
            speak("Could not understand, please try again")
        }
        val intent = Intent(this, VoiceInputActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun handleVoiceCommand(command: String) {
        val result = VoiceCommandParser.parse(command, if (::locationDbHelper.isInitialized) locationDbHelper else null)
        when (result) {
            is VoiceCommandResult.NavigateTo -> {
                setNavigationDestination(result.name, result.latLng)
                speak("Navigating to ${result.name}")
                setMode(VisionMode.GPS_NAVIGATION)
                launchNavigationScreen()
            }
            is VoiceCommandResult.SwitchMode -> {
                val name = when (result.mode) {
                    VisionMode.OBSTACLE_DETECTION -> "Obstacle Detection"
                    VisionMode.OCR_TEXT_RECOGNITION -> "OCR Detection"
                    VisionMode.GPS_NAVIGATION -> "GPS Navigation"
                    VisionMode.IDLE -> "Idle"
                }
                speak("Opening $name")
                setMode(result.mode)
            }
            is VoiceCommandResult.OpenCamera -> {
                speak("Camera stream mode active")
            }
            is VoiceCommandResult.LocationNotFound -> {
                speak("Location ${result.query} not found")
            }
            is VoiceCommandResult.Unrecognized -> {
                speak("Command not recognized. Try: navigate to a place, enable OCR, or enable obstacle detection")
            }
        }
    }

    // ── SOS ───────────────────────────────────────────────────────────────────

    /** Triggers the SOS emergency alert flow. */
    fun triggerSos() {
        Log.d(TAG, "SOS triggered")
        _engineState.update { it.copy(sosActive = true, sosSmsSentTo = null, sosSmsFail = null) }

        val user = currentUser
        if (user == null) {
            _engineState.update { it.copy(sosSmsFail = "No user signed in") }
            return
        }

        val phone = user.emergencyContactPhone
        if (phone.isNullOrBlank()) {
            _engineState.update { it.copy(sosSmsFail = "No emergency contact phone set") }
            return
        }

        val hasSmsPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (hasSmsPermission) {
            sendSosSms(user)
        } else {
            _engineState.update { it.copy(sosSmsFail = "SMS permission not granted") }
        }

        launchSosScreen()
    }

    private fun launchSosScreen() {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "com.example.visionmate.ACTION_SOS"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, SOS_NOTIFICATION_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, SOS_CHANNEL_ID)
            .setContentTitle("⚠️ SOS Alert Triggered")
            .setContentText("VisionMate SOS activated. Tap to open.")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setVibrate(longArrayOf(0, 500, 200, 500))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            builder.setFullScreenIntent(pendingIntent, true)
        }
        getSystemService(NotificationManager::class.java).notify(SOS_NOTIFICATION_ID, builder.build())
    }

    /** Dismisses the SOS overlay state. */
    fun dismissSos() {
        _engineState.update { it.copy(sosActive = false, sosSmsSentTo = null, sosSmsFail = null) }
    }

    private fun sendSosSms(user: User) {
        val phone = user.emergencyContactPhone ?: return
        val locationStr = getBestLastLocation()
        val conditions = if (!user.medicalConditions.isNullOrBlank()) " Medical: ${user.medicalConditions}." else ""
        val message = "🆘 SOS! ${user.name} needs help!$locationStr$conditions Please respond immediately."

        try {
            @Suppress("DEPRECATION")
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(SmsManager::class.java)
            } else {
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(message)
            smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
            _engineState.update { it.copy(sosSmsSentTo = phone) }
            Log.d(TAG, "SOS SMS sent to $phone")
        } catch (e: Exception) {
            _engineState.update { it.copy(sosSmsFail = e.message ?: "Send failed") }
            Log.e(TAG, "SOS SMS failed", e)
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

    // ── ML processing loop ────────────────────────────────────────────────────

    private fun startEspStreamAndProcessing() {
        processingJob?.cancel()

        when (cameraSource) {
            CameraSource.ESP32_CAMERA -> {
                espStreamManager.start(serviceScope)
                processingJob = serviceScope.launch {
                    espStreamManager.frameFlow.collect { bitmap ->
                        val state = _engineState.value
                        if (!state.isProcessing && !state.isSpeaking) {
                            when (state.currentMode) {
                                VisionMode.OBSTACLE_DETECTION -> processObstacleFrame(bitmap)
                                VisionMode.OCR_TEXT_RECOGNITION -> processOcrFrame(bitmap)
                                else -> { /* no processing needed */ }
                            }
                        }
                    }
                }
            }
            CameraSource.MOBILE_CAMERA -> {
                // Only start service capture if the UI screen has not taken over.
                // When the Activity is in the foreground, MobileCameraViewer drives frames;
                // the service camera is only active while the app is in the background.
                if (!isForegroundCameraActive) {
                    serviceCameraCapture.start(this) { bitmap ->
                        val state = _engineState.value
                        if (!state.isProcessing && !state.isSpeaking) {
                            serviceScope.launch {
                                when (state.currentMode) {
                                    VisionMode.OBSTACLE_DETECTION -> processObstacleFrame(bitmap)
                                    VisionMode.OCR_TEXT_RECOGNITION -> processOcrFrame(bitmap)
                                    else -> {}
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Alias used internally to restart capture after a foreground→background transition. */
    private fun startProcessingForCurrentMode() = startEspStreamAndProcessing()

    private suspend fun processObstacleFrame(bitmap: Bitmap) {
        _engineState.update { it.copy(isProcessing = true) }
        try {
            val results = obstacleDetector.detectObjects(bitmap)
            _engineState.update { it.copy(lastDetectionResults = results, isProcessing = false) }

            if (results.isNotEmpty() && ttsReady) {
                val verbosity = com.example.visionmate.screens.GlobalSettingsState.settings.alertVerbosity
                val toSpeak = results.take(3).filter { detection ->
                    val label = detection.label.replaceFirstChar { c -> c.uppercase() }
                    val distance = when {
                        detection.confidence > 0.8f -> "very near"
                        detection.confidence > 0.6f -> "near"
                        detection.confidence > 0.4f -> "medium distance"
                        else -> "far"
                    }
                    alertThrottleManager.shouldAnnounce(label, distance, verbosity = verbosity)
                }
                if (toSpeak.isNotEmpty()) {
                    _engineState.update { it.copy(isSpeaking = true) }
                    toSpeak.forEachIndexed { index, detection ->
                        val label = detection.label.replaceFirstChar { c -> c.uppercase() }
                        val distance = when {
                            detection.confidence > 0.8f -> "very near"
                            detection.confidence > 0.6f -> "near"
                            detection.confidence > 0.4f -> "medium distance"
                            else -> "far"
                        }
                        alertThrottleManager.recordAnnouncement(label, distance)
                        val msg = "$label, $distance"
                        val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                        val uttId = if (index == toSpeak.lastIndex) "obstacle_last" else "obstacle_$index"
                        textToSpeech?.speak(msg, queueMode, null, uttId)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Obstacle processing error", e)
            _engineState.update { it.copy(isProcessing = false) }
        }
    }

    private suspend fun processOcrFrame(bitmap: Bitmap) {
        _engineState.update { it.copy(isProcessing = true) }
        try {
            val text = ocrProcessor.recognizeText(bitmap)
            _engineState.update { it.copy(recognizedText = text, isProcessing = false) }

            if (text.isNotEmpty() && ttsReady) {
                _engineState.update { it.copy(isSpeaking = true) }
                textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ocr_utterance")
            }
        } catch (e: Exception) {
            Log.e(TAG, "OCR processing error", e)
            _engineState.update { it.copy(isProcessing = false) }
        }
    }

    // ── Notification ──────────────────────────────────────────────────────────

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "VisionMate System",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps VisionMate's vision engine running in the background"
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun createSosNotificationChannel() {
        val channel = NotificationChannel(
            SOS_CHANNEL_ID,
            "VisionMate SOS",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Emergency SOS alert notifications"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, VisionEngineService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val state = _engineState.value
        val modeText = modeName(state.currentMode)
        val statusText = if (state.isConnectedToEsp32) "Connected" else "Disconnected"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("VisionMate System Action")
            .setContentText("Mode: $modeText • ESP32: $statusText")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(openAppPending)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop VisionMate",
                stopPending
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun modeName(mode: VisionMode): String = when (mode) {
        VisionMode.IDLE -> "Idle"
        VisionMode.OBSTACLE_DETECTION -> "Obstacle Detection"
        VisionMode.OCR_TEXT_RECOGNITION -> "OCR Text Recognition"
        VisionMode.GPS_NAVIGATION -> "GPS Navigation"
    }
}
