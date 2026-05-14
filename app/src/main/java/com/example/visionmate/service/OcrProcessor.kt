package com.example.visionmate.service

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.visionmate.data.PerformanceTracker
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Non-Compose OCR processor wrapping ML Kit Text Recognition. */
class OcrProcessor {

    companion object {
        private const val TAG = "OcrProcessor"
    }

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Runs ML Kit text recognition on [bitmap]. Returns recognized text or empty string. */
    suspend fun recognizeText(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val inferenceStart = SystemClock.elapsedRealtime()

            val visionText = suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { text ->
                        continuation.resume(text)
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "OCR failed", e)
                        continuation.resume(null)
                    }
            }

            val inferenceMs = SystemClock.elapsedRealtime() - inferenceStart
            val result = visionText?.text?.trim() ?: ""
            PerformanceTracker.logOcrInference(inferenceMs, result.length, result.take(100))

            if (result.isNotEmpty()) {
                Log.d(TAG, "OCR result: '${result.take(50)}' (${result.length} chars)")
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error during OCR", e)
            ""
        }
    }

    fun close() {
        recognizer.close()
    }
}
