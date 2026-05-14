package com.example.visionmate.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.visionmate.data.Esp32Config
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Non-Compose ESP32-CAM stream manager — emits decoded [Bitmap] frames via [frameFlow].
 * Auto-detects single-JPEG capture vs MJPEG multipart streams.
 */
class EspStreamManager {

    companion object {
        private const val TAG = "EspStreamManager"
    }

    private val _frameFlow = MutableSharedFlow<Bitmap>(replay = 1, extraBufferCapacity = 1)
    val frameFlow: SharedFlow<Bitmap> = _frameFlow

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private var streamJob: Job? = null

    @Volatile
    private var isStreaming = false

    /** Starts streaming, trying each URL in [Esp32Config.FALLBACK_STREAM_URLS]. */
    fun start(scope: CoroutineScope) {
        stop()
        isStreaming = true
        streamJob = scope.launch(Dispatchers.IO) {
            for (streamUrl in Esp32Config.FALLBACK_STREAM_URLS) {
                if (!isStreaming) break
                try {
                    Log.d(TAG, "Trying stream URL: $streamUrl")
                    connectAndStream(streamUrl)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed on $streamUrl: ${e.message}")
                }
            }
            _isConnected.value = false
            Log.w(TAG, "All fallback URLs exhausted")
        }
    }

    fun stop() {
        isStreaming = false
        streamJob?.cancel()
        streamJob = null
        _isConnected.value = false
    }

    private suspend fun connectAndStream(streamUrl: String) {
        if (streamUrl.contains("capture") || streamUrl.contains("stream")) {
            try {
                val baseUrl = Esp32Config.BASE_URL
                URL("$baseUrl/control?var=framesize&val=10").openConnection().getInputStream().close()
                URL("$baseUrl/control?var=quality&val=10").openConnection().getInputStream().close()
                URL("$baseUrl/control?var=stream&val=1").openConnection().getInputStream().close()
                delay(2000)
            } catch (e: Exception) {
                Log.w(TAG, "Stream initialization commands failed: ${e.message}")
            }
        }

        val url = URL(streamUrl)
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 3000
        connection.readTimeout = 5000
        connection.setRequestProperty("Connection", "close")
        connection.setRequestProperty("User-Agent", "VisionMate-App")

        val responseCode = connection.responseCode
        if (responseCode != 200) {
            connection.disconnect()
            throw Exception("HTTP $responseCode: ${connection.responseMessage}")
        }

        _isConnected.value = true
        Log.d(TAG, "Connected to $streamUrl")

        val contentType = connection.contentType ?: ""
        val inputStream = connection.inputStream

        try {
            if (contentType.contains("image/jpeg") && !contentType.contains("multipart")) {
                // Single image capture — poll at ~20 fps
                val imageData = inputStream.readBytes()
                val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
                if (bitmap != null) {
                    _frameFlow.tryEmit(bitmap)
                }

                while (isStreaming) {
                    delay(50)
                    try {
                        val refreshConnection = URL(streamUrl).openConnection() as HttpURLConnection
                        refreshConnection.requestMethod = "GET"
                        refreshConnection.connectTimeout = 1000
                        refreshConnection.readTimeout = 2000
                        refreshConnection.setRequestProperty("Connection", "close")
                        if (refreshConnection.responseCode == 200) {
                            val refreshData = refreshConnection.inputStream.readBytes()
                            val refreshBitmap = BitmapFactory.decodeByteArray(refreshData, 0, refreshData.size)
                            if (refreshBitmap != null) {
                                _frameFlow.tryEmit(refreshBitmap)
                            }
                        }
                        refreshConnection.disconnect()
                    } catch (e: Exception) {
                        Log.w(TAG, "Image refresh failed: ${e.message}")
                    }
                }
            } else {
                // MJPEG stream — byte-level JPEG marker scanning
                Log.d(TAG, "Detected MJPEG stream — using marker-based parser")
                val bufferedStream = BufferedInputStream(inputStream, 16384)
                var frameCount = 0

                while (isStreaming) {
                    if (!scanForMarker(bufferedStream, 0xFF, 0xD8)) break
                    val jpegData = readUntilEoi(bufferedStream) ?: break

                    val bitmap = BitmapFactory.decodeByteArray(jpegData, 0, jpegData.size)
                    if (bitmap != null) {
                        _frameFlow.tryEmit(bitmap)
                        frameCount++
                        if (frameCount % 10 == 0) {
                            Log.d(TAG, "Decoded frame $frameCount")
                        }
                    }
                }
                bufferedStream.close()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun scanForMarker(stream: BufferedInputStream, b1: Int, b2: Int): Boolean {
        var prev = -1
        while (true) {
            val curr = stream.read()
            if (curr == -1) return false
            if (prev == b1 && curr == b2) return true
            prev = curr
        }
    }

    /** Reads bytes until JPEG EOI marker, prepending the already-consumed SOI marker. */
    private fun readUntilEoi(stream: BufferedInputStream): ByteArray? {
        val buffer = ByteArrayOutputStream(65536)
        buffer.write(0xFF)
        buffer.write(0xD8)

        var prev = -1
        while (true) {
            val curr = stream.read()
            if (curr == -1) return null
            buffer.write(curr)
            if (prev == 0xFF && curr == 0xD9) {
                return buffer.toByteArray()
            }
            prev = curr
        }
    }
}
