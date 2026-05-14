package com.example.visionmate.screens

import android.graphics.Bitmap
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.visionmate.components.MjpegStreamViewer
import com.example.visionmate.components.MobileCameraViewer
import com.example.visionmate.data.AlertThrottleManager
import com.example.visionmate.data.CustomObjectDetectorHelper
import com.example.visionmate.data.Esp32Config
import com.example.visionmate.data.PerformanceTracker
import com.example.visionmate.ui.theme.*
import kotlinx.coroutines.launch
import java.util.*

/**
 * Converts an ML Kit label string to a display-ready title-cased string.
 *
 * ML Kit labels are typically lowercase (e.g. `"person"`, `"car"`).
 * This helper capitalises only the first character before displaying it in the UI
 * or before passing it to [speakDetections].
 *
 * @param label  Raw ML Kit detection label (e.g. `"bicycle"`).
 * @return       Title-cased label (e.g. `"Bicycle"`).
 */
fun mapLabelToDisplay(label: String): String {
    return label.replaceFirstChar { it.uppercase() }
}

/**
 * Full-screen obstacle detection view that continuously analyses camera frames for objects
 * and announces them aloud via [TextToSpeech].
 *
 * ### Data flow
 * ```
 * Camera (phone or ESP32)
 *   ↓ bitmap frames via onBitmapUpdate
 * [CustomObjectDetectorHelper.detectObjects]
 *   ↓ List<DetectionResult>
 * [speakDetections] → TTS announcements
 *   + detectedObjects state → overlaid text card
 * ```
 *
 * ### Processing guard
 * A `LaunchedEffect` on [currentBitmap] only submits a frame for inference when **both**
 * `isProcessing == false` and `isSpeaking == false`. This ensures strictly sequential
 * processing: the next frame is not analysed until the current one's speech is finished,
 * preventing audio overlap and CPU overload.
 *
 * ### Camera source
 * Reads [GlobalSettingsState.settings.cameraSource]:
 * - [CameraSource.MOBILE_CAMERA] → [MobileCameraViewer]
 * - [CameraSource.ESP32_CAMERA]  → [MjpegStreamViewer] polling [Esp32Config.CAPTURE_URL]
 *
 * @param onBackClick Called when the user taps the floating back button.
 */
@Composable
fun ObstacleDetectionScreen(
    onBackClick: () -> Unit,
    cameraReady: Boolean = true
) {
    val context = LocalContext.current
    val cameraSource = GlobalSettingsState.settings.cameraSource

    val detector = remember { CustomObjectDetectorHelper(context) }
    val alertThrottleManager = remember { AlertThrottleManager() }
    val alertVerbosity = GlobalSettingsState.settings.alertVerbosity

    var detectedObjects by remember { mutableStateOf<List<CustomObjectDetectorHelper.DetectionResult>>(emptyList()) }
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    // Performance tracking: timestamp when the current frame arrived
    var frameArrivalTime by remember { mutableStateOf(0L) }

    val esp32Url = Esp32Config.CAPTURE_URL

    // Initialize PerformanceTracker and start session
    LaunchedEffect(Unit) {
        PerformanceTracker.init(context)
        PerformanceTracker.startSession(PerformanceTracker.Feature.OBSTACLE_DETECTION, "obstacle")
    }

    // Power sampling coroutine — samples every 2 seconds while screen is active
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            PerformanceTracker.samplePowerDraw(PerformanceTracker.Feature.OBSTACLE_DETECTION)
        }
    }

    LaunchedEffect(Unit) {
        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.US
                // Set up listener for TTS completion
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        android.util.Log.d("ObstacleScreen", "Speech started")
                    }

                    override fun onDone(utteranceId: String?) {
                        // Only reset when the LAST queued utterance finishes
                        if (utteranceId == "obstacle_last") {
                            android.util.Log.d("ObstacleScreen", "All speech completed, ready for next frame")
                            isSpeaking = false
                        }
                    }

                    override fun onError(utteranceId: String?) {
                        android.util.Log.e("ObstacleScreen", "Speech error")
                        isSpeaking = false
                    }
                })
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(currentBitmap) {
        currentBitmap?.let { bitmap ->
            // Skip if already processing or speaking (sequential processing)
            if (!isProcessing && !isSpeaking) {
                isProcessing = true
                frameArrivalTime = android.os.SystemClock.elapsedRealtime()
                coroutineScope.launch {
                    val results = detector.detectObjects(bitmap)
                    detectedObjects = results

                    // Log frame as processed for FPS calculation
                    PerformanceTracker.logFrameProcessed(PerformanceTracker.Feature.OBSTACLE_DETECTION)

                    // Filter through throttle manager before speaking
                    val toAnnounce = results.take(3).filter { detection ->
                        val label = detection.label.replaceFirstChar { c -> c.uppercase() }
                        val distance = when {
                            detection.confidence > 0.8f -> "very near"
                            detection.confidence > 0.6f -> "near"
                            detection.confidence > 0.4f -> "medium distance"
                            else -> "far"
                        }
                        alertThrottleManager.shouldAnnounce(label, distance, verbosity = alertVerbosity)
                    }

                    if (toAnnounce.isNotEmpty()) {
                        isSpeaking = true
                        // Log end-to-end latency (frame arrival → TTS speak call)
                        val e2eMs = android.os.SystemClock.elapsedRealtime() - frameArrivalTime
                        PerformanceTracker.logObstacleEndToEnd(e2eMs, toAnnounce.size)

                        // Record announcements
                        toAnnounce.forEach { detection ->
                            val label = detection.label.replaceFirstChar { c -> c.uppercase() }
                            val distance = when {
                                detection.confidence > 0.8f -> "very near"
                                detection.confidence > 0.6f -> "near"
                                detection.confidence > 0.4f -> "medium distance"
                                else -> "far"
                            }
                            alertThrottleManager.recordAnnouncement(label, distance)
                        }
                        speakDetections(toAnnounce, textToSpeech)
                    }

                    isProcessing = false
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        // Camera Stream
        if (cameraSource == CameraSource.MOBILE_CAMERA) {
            MobileCameraViewer(
                modifier = Modifier.fillMaxSize(),
                cameraReady = cameraReady,
                onBitmapUpdate = { bitmap -> currentBitmap = bitmap },
                onError = { error ->
                    android.util.Log.e("ObstacleDetection", "Mobile camera error: $error")
                }
            )
        } else {
            MjpegStreamViewer(
                streamUrl = esp32Url,
                modifier = Modifier.fillMaxSize(),
                onBitmapUpdate = { bitmap -> currentBitmap = bitmap }
            )
        }

        // Back Button
        IconButton(
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 48.dp, start = 16.dp)
                .clip(CircleShape)
                .background(DarkCard.copy(alpha = 0.8f))
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextWhite
            )
        }

        // Detection Status Card
        if (detectedObjects.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 16.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = DarkCard.copy(alpha = 0.9f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, CyanAccent.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Objects: ${detectedObjects.size}",
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    detectedObjects.take(3).forEach { detection ->
                        val displayLabel = mapLabelToDisplay(detection.label)
                        Text(
                            text = "  $displayLabel (${(detection.confidence * 100).toInt()}%)",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Processing indicator
        if (isProcessing) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 80.dp)
                    .clip(CircleShape)
                    .background(DarkCard.copy(alpha = 0.8f))
                    .padding(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = CyanAccent,
                    strokeWidth = 2.dp
                )
            }
        }

        // Loading indicator
        if (currentBitmap == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DarkBackground.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(48.dp),
                        color = CyanAccent
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Connecting to Camera...",
                        color = TextSecondary,
                        fontSize = 16.sp
                    )
                }
            }
        }

        // Bottom info panel
        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = DarkCard.copy(alpha = 0.9f)
            )
        ) {
            Column(
                modifier = Modifier
                    .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = "Object Detection",
                    fontWeight = FontWeight.Bold,
                    color = TextWhite,
                    fontSize = 14.sp
                )
                Text(
                    text = "ML Kit Image Labeling (400+ objects)",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            PerformanceTracker.stopSession()
            textToSpeech?.shutdown()
            detector.close()
            alertThrottleManager.reset()
        }
    }
}

/**
 * Speaks up to three detected objects in a single queued TTS sequence.
 *
 * Each detection is converted to a sentence: **"Label, distance"** where distance
 * is estimated from the ML Kit confidence score:
 *
 * | Confidence range | Distance phrase  |
 * |------------------|------------------|
 * | > 0.80           | "very near"      |
 * | > 0.60           | "near"           |
 * | > 0.40           | "medium distance"|
 * | \u2264 0.40           | "far"            |
 *
 * The first item is spoken with [TextToSpeech.QUEUE_FLUSH] to discard any stale speech
 * from the previous frame. Subsequent items use [TextToSpeech.QUEUE_ADD].
 * The **last** utterance receives the ID `"obstacle_last"` so that the
 * [UtteranceProgressListener] in [ObstacleDetectionScreen] can reset `isSpeaking = false`
 * once all audio is complete.
 *
 * @param detections  Up to 3 [CustomObjectDetectorHelper.DetectionResult] entries to announce.
 * @param textToSpeech Initialised TTS engine, or `null` if not yet ready.
 */
private fun speakDetections(
    detections: List<CustomObjectDetectorHelper.DetectionResult>,
    textToSpeech: TextToSpeech?
) {
    if (detections.isNotEmpty() && textToSpeech != null) {
        // Speak each object with estimated distance, nearest first
        detections.forEachIndexed { index, detection ->
            val label = detection.label.replaceFirstChar { it.uppercase() }
            val distance = when {
                detection.confidence > 0.8f -> "very near"
                detection.confidence > 0.6f -> "near"
                detection.confidence > 0.4f -> "medium distance"
                else -> "far"
            }
            val message = "$label, $distance"

            android.util.Log.d("ObstacleScreen", "Queuing speech [$index]: $message")

            // First item flushes any stale speech, rest are queued sequentially
            textToSpeech.speak(
                message,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                if (index == detections.lastIndex) "obstacle_last" else "obstacle_$index"
            )
        }
    }
}
