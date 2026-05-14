package com.example.visionmate.data

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** ML Kit on-device image labeling helper (400+ categories). Runs on [Dispatchers.Default]. */
class CustomObjectDetectorHelper(private val context: Context) {

    companion object {
        private const val TAG = "MLKitImageLabeler"
        private const val CONFIDENCE_THRESHOLD = 0.5f
    }

    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)

    data class DetectionResult(
        val label: String,
        val confidence: Float
    )

    /** Runs image labeling on [bitmap], returning labels above [CONFIDENCE_THRESHOLD] sorted by confidence. */
    suspend fun detectObjects(bitmap: Bitmap): List<DetectionResult> = withContext(Dispatchers.Default) {
        val results = mutableListOf<DetectionResult>()
        val inferenceStart = SystemClock.elapsedRealtime()

        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)

            val labels = suspendCancellableCoroutine { continuation ->
                labeler.process(inputImage)
                    .addOnSuccessListener { labels ->
                        continuation.resume(labels)
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Labeling failed", e)
                        continuation.resume(emptyList())
                    }
            }

            labels.forEach { label ->
                val confidence = label.confidence
                if (confidence >= CONFIDENCE_THRESHOLD) {
                    results.add(DetectionResult(
                        label = label.text.lowercase(),
                        confidence = confidence
                    ))
                    Log.d(TAG, "Detected: ${label.text} (${(confidence * 100).toInt()}%)")
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error during detection", e)
        }

        results.sortByDescending { it.confidence }

        // Log inference latency to PerformanceTracker
        val inferenceMs = SystemClock.elapsedRealtime() - inferenceStart
        if (results.isNotEmpty()) {
            val top = results.first()
            val distanceCategory = when {
                top.confidence > 0.8f -> "very near"
                top.confidence > 0.6f -> "near"
                top.confidence > 0.4f -> "medium distance"
                else -> "far"
            }
            PerformanceTracker.logObstacleInference(inferenceMs, results.size, top.label, top.confidence, distanceCategory)
        } else {
            PerformanceTracker.logObstacleInference(inferenceMs, 0, "", 0f, "")
        }

        results
    }

    /** Converts a detection into a TTS-ready sentence like "Person detected very near". */
    fun getDetectionMessage(detection: DetectionResult): String {
        val distance = when {
            detection.confidence > 0.8f -> "very near"
            detection.confidence > 0.6f -> "near"
            detection.confidence > 0.4f -> "medium distance"
            else -> "far"
        }

        val label = detection.label.replaceFirstChar { it.uppercase() }
        return "$label detected $distance"
    }

    fun close() {
        Log.d(TAG, "ImageLabeler closed")
    }
}
