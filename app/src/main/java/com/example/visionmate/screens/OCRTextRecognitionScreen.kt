package com.example.visionmate.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.visionmate.components.MjpegStreamViewer
import com.example.visionmate.components.MobileCameraViewer
import com.example.visionmate.data.Esp32Config
import com.example.visionmate.data.PerformanceTracker
import com.example.visionmate.ui.theme.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.*

/**
 * Full-screen OCR (Optical Character Recognition) composable that continuously reads
 * text from the active camera source and announces it through [TextToSpeech].
 *
 * ### Data flow
 * ```
 * Camera (phone or ESP32)
 *   ↓ bitmap per frame via onBitmapUpdate
 * processBitmapForOCR()
 *   ↓  ML Kit TextRecognition
 * recognizedText → displayed in bottom overlay card
 * TTS.speak() → audio announcement
 * ```
 *
 * ### Sequential processing guard
 * `processBitmapForOCR` checks `isProcessing` and `isSpeaking` before accepting a
 * frame. This ensures one frame is fully processed and announced before the next is
 * attempted, preventing audio overlap and unnecessary ML inferences.
 *
 * ### Camera source
 * Reads [GlobalSettingsState.settings.cameraSource]:
 * - [CameraSource.MOBILE_CAMERA] → [MobileCameraViewer]
 * - [CameraSource.ESP32_CAMERA]  → [MjpegStreamViewer] with a list of fallback URLs
 *   (`/stream`, `/stream-container`, `/capture`, `//mjpeg`, `/`) tried in sequence.
 *
 * @param onBackClick Called when the user taps the back arrow in the top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OCRTextRecognitionScreen(onBackClick: () -> Unit, cameraReady: Boolean = true) {

    val context = LocalContext.current
    val cameraSource = GlobalSettingsState.settings.cameraSource

    var recognizedText by remember { mutableStateOf("") }
    var textBounds by remember { mutableStateOf<List<Rect>>(emptyList()) }
    val isProcessing = remember { mutableStateOf(false) }
    var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isSpeaking by remember { mutableStateOf(false) }
    // Performance tracking: timestamp when the current frame arrived
    var frameArrivalTime by remember { mutableStateOf(0L) }

    // Initialize PerformanceTracker and start session
    LaunchedEffect(Unit) {
        PerformanceTracker.init(context)
        PerformanceTracker.startSession(PerformanceTracker.Feature.OCR_TEXT_RECOGNITION, "ocr")
    }

    // Power sampling coroutine — samples every 2 seconds while screen is active
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            PerformanceTracker.samplePowerDraw(PerformanceTracker.Feature.OCR_TEXT_RECOGNITION)
        }
    }

    val hasCameraPermission = ContextCompat.checkSelfPermission(
        context, Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    val fallbackStreamUrls = Esp32Config.FALLBACK_STREAM_URLS

    var currentStreamIndex by remember { mutableStateOf(0) }
    var hasError by remember { mutableStateOf(false) }

    val currentStreamUrl = fallbackStreamUrls.getOrNull(currentStreamIndex) ?: fallbackStreamUrls.first()

    LaunchedEffect(Unit) {
        textToSpeech = TextToSpeech(context) {
            if (it == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.US
                // Set up listener for utterance completion
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        android.util.Log.d("OCRScreen", "Speech started")
                    }

                    override fun onDone(utteranceId: String?) {
                        android.util.Log.d("OCRScreen", "Speech completed, ready for next frame")
                        isSpeaking = false
                    }

                    override fun onError(utteranceId: String?) {
                        android.util.Log.e("OCRScreen", "Speech error")
                        isSpeaking = false
                    }
                })
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            PerformanceTracker.stopSession()
            textToSpeech?.shutdown()
        }
    }

    /**
     * Submits a camera [bitmap] to ML Kit Text Recognition and speaks the result.
     *
     * **Guard conditions** (frame is skipped if any are true):
     * - [bitmap] is `null`
     * - `isProcessing.value == true` (inference already in progress)
     * - `isSpeaking == true` (TTS announcement still playing)
     *
     * **On success:**
     * 1. Extracts bounding boxes from all word elements in [visionText.textBlocks] and
     *    stores them in [textBounds] (used to draw highlight overlays on the canvas).
     * 2. Sets [recognizedText] to the full recognised string.
     * 3. If the recognised text is non-empty, calls [TextToSpeech.speak] with
     *    [TextToSpeech.QUEUE_FLUSH] and utterance ID `"ocr_utterance"`.
     * 4. Sets `isSpeaking = true`; the [UtteranceProgressListener.onDone] callback
     *    resets it to `false` when audio finishes.
     *
     * @param bitmap The raw camera frame to analyse, or `null` if the frame is unavailable.
     */
    fun processBitmapForOCR(bitmap: Bitmap?) {
        // Skip if already processing/speaking (true sequential processing)
        if (bitmap == null || isProcessing.value || isSpeaking) {
            android.util.Log.d("OCRScreen", "Frame skipped - isProcessing=${isProcessing.value}, isSpeaking=$isSpeaking")
            return
        }

        isProcessing.value = true
        frameArrivalTime = android.os.SystemClock.elapsedRealtime()
        android.util.Log.d("OCRScreen", "=== PROCESSING NEW FRAME ===")

        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val inferenceStart = android.os.SystemClock.elapsedRealtime()

        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val inferenceMs = android.os.SystemClock.elapsedRealtime() - inferenceStart
                val bounds = visionText.textBlocks.flatMap { block ->
                    block.lines.flatMap { line ->
                        line.elements.mapNotNull { it.boundingBox }
                    }
                }
                recognizedText = visionText.text
                textBounds = bounds

                val cleanedText = visionText.text.trim()

                // Log OCR inference latency and result
                PerformanceTracker.logOcrInference(inferenceMs, cleanedText.length, cleanedText.take(100))
                PerformanceTracker.logFrameProcessed(PerformanceTracker.Feature.OCR_TEXT_RECOGNITION)

                android.util.Log.d("OCRScreen", "OCR Recognition: '$cleanedText' (${cleanedText.length} chars)")

                if (cleanedText.isNotEmpty()) {
                    // Speak the recognized text
                    isSpeaking = true
                    // Log end-to-end latency (frame arrival → TTS speak call)
                    val e2eMs = android.os.SystemClock.elapsedRealtime() - frameArrivalTime
                    PerformanceTracker.logOcrEndToEnd(e2eMs, cleanedText.length)

                    android.util.Log.d("OCRScreen", "Starting TTS: '$cleanedText'")
                    
                    textToSpeech?.speak(
                        cleanedText,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "ocr_utterance"
                    )
                } else {
                    android.util.Log.d("OCRScreen", "No text detected in this frame")
                }
            }
            .addOnCompleteListener {
                isProcessing.value = false
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        // Dark top bar
        TopAppBar(
            title = {
                Text(
                    "OCR Text Recognition",
                    color = TextWhite,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
            },
            navigationIcon = {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TextWhite)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = DarkSurface
            )
        )

        Box(modifier = Modifier.weight(1f)) {

            if (cameraSource == CameraSource.MOBILE_CAMERA) {
                MobileCameraViewer(
                    modifier = Modifier.fillMaxSize(),
                    cameraReady = cameraReady,
                    onBitmapUpdate = { bitmap ->
                        currentBitmap = bitmap
                        processBitmapForOCR(bitmap)
                    },
                    onError = { error ->
                        android.util.Log.e("OCRScreen", "Mobile camera error: $error")
                    }
                )
            } else if (hasError) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(DarkBackground),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Unable to connect to ESP32 camera",
                            color = TextWhite,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Please check ESP32 connection",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                MjpegStreamViewer(
                    streamUrl = currentStreamUrl,
                    modifier = Modifier.fillMaxSize(),
                    onBitmapUpdate = { bitmap ->
                        currentBitmap = bitmap
                        processBitmapForOCR(bitmap)
                    },
                    onError = { error ->
                        android.util.Log.e("OCRScreen", "MJPEG Stream Error: $error")

                        if (currentStreamIndex < fallbackStreamUrls.size - 1) {
                            currentStreamIndex++
                            hasError = false
                            android.util.Log.d("OCRScreen", "Trying fallback URL: ${fallbackStreamUrls[currentStreamIndex]}")
                        } else {
                            hasError = true
                        }
                    }
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    textBounds.forEach { rect ->
                        drawRoundRect(
                            color = CyanAccent,
                            topLeft = Offset(rect.left.toFloat(), rect.top.toFloat()),
                            size = Size(rect.width().toFloat(), rect.height().toFloat()),
                            style = Stroke(width = 2.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }
                }
            }
        }

        // Bottom status bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DarkSurface)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isProcessing.value) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusYellow)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Analyzing...",
                        color = StatusYellow,
                        fontSize = 14.sp
                    )
                } else if (isSpeaking) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusGreen)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Speaking: ${recognizedText.take(30)}${if (recognizedText.length > 30) "..." else ""}",
                        color = StatusGreen,
                        fontSize = 14.sp
                    )
                } else if (recognizedText.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusGreen)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Text detected: ${recognizedText.take(30)}${if (recognizedText.length > 30) "..." else ""}",
                        color = StatusGreen,
                        fontSize = 14.sp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(TextSecondary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Point camera at text to read it",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}