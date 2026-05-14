package com.example.visionmate.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.example.visionmate.data.Esp32Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Compose component that connects to an ESP32-CAM endpoint and renders live frames.
 * Auto-detects single-JPEG capture vs MJPEG multipart streams.
 */
@Composable
fun MjpegStreamViewer(
    streamUrl: String,
    modifier: Modifier = Modifier,
    onError: (String) -> Unit = {},
    onBitmapUpdate: (Bitmap) -> Unit = {}
) {
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isStreaming by remember { mutableStateOf(true) }

    LaunchedEffect(streamUrl) {
        isStreaming = true
        withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("MjpegStreamViewer", "Attempting to connect to: $streamUrl")
                
                // Try to start the stream if it's not already running
                if (streamUrl.contains("capture") || streamUrl.contains("stream")) {
                    try {
                        val baseUrl = Esp32Config.BASE_URL
                        android.util.Log.d("MjpegStreamViewer", "Starting ESP32 camera stream...")
                        
                        // Start the stream
                        URL("$baseUrl/control?var=framesize&val=10").openConnection().getInputStream().close()
                        URL("$baseUrl/control?var=quality&val=10").openConnection().getInputStream().close()
                        URL("$baseUrl/control?var=stream&val=1").openConnection().getInputStream().close()
                        
                        // Wait a moment for stream to initialize
                        kotlinx.coroutines.delay(2000)
                        
                    } catch (e: Exception) {
                        android.util.Log.w("MjpegStreamViewer", "Stream initialization failed: ${e.message}")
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
                android.util.Log.d("MjpegStreamViewer", "HTTP Response Code: $responseCode")
                
                if (responseCode != 200) {
                    throw Exception("HTTP $responseCode: ${connection.responseMessage}")
                }
                
                val inputStream = connection.inputStream
                
                // Check if it's a single image or MJPEG stream
                val contentType = connection.contentType ?: ""
                android.util.Log.d("MjpegStreamViewer", "Content-Type: $contentType")
                
                if (contentType.contains("image/jpeg") && !contentType.contains("multipart")) {
                    // Single image capture — poll at ~20 fps
                    android.util.Log.d("MjpegStreamViewer", "Detected single image capture")
                    val imageData = inputStream.readBytes()
                    val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
                    if (bitmap != null) {
                        currentBitmap = bitmap
                        onBitmapUpdate(bitmap)
                        android.util.Log.d("MjpegStreamViewer", "Successfully decoded single image")
                        
                        // Continue to refresh the image periodically for live effect
                        while (isStreaming) {
                            kotlinx.coroutines.delay(50) // 20 FPS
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
                                        currentBitmap = refreshBitmap
                                        onBitmapUpdate(refreshBitmap)
                                    }
                                }
                                refreshConnection.disconnect()
                            } catch (e: Exception) {
                                android.util.Log.w("MjpegStreamViewer", "Image refresh failed: ${e.message}")
                            }
                        }
                    }
                } else {
                    // MJPEG stream — use byte-level JPEG marker scanning
                    // This avoids the BufferedReader + InputStream corruption bug.
                    android.util.Log.d("MjpegStreamViewer", "Detected MJPEG stream — using marker-based parser")
                    val bufferedStream = BufferedInputStream(inputStream, 16384)
                    var frameCount = 0

                    while (isStreaming) {
                        // Scan for JPEG SOI marker (0xFF 0xD8)
                        if (!scanForMarker(bufferedStream, 0xFF, 0xD8)) break

                        // Read JPEG data until EOI marker (0xFF 0xD9)
                        val jpegData = readUntilEoi(bufferedStream) ?: break

                        val bitmap = BitmapFactory.decodeByteArray(jpegData, 0, jpegData.size)
                        if (bitmap != null) {
                            currentBitmap = bitmap
                            onBitmapUpdate(bitmap)
                            frameCount++
                            if (frameCount % 10 == 0) {
                                android.util.Log.d("MjpegStreamViewer", "Successfully decoded frame $frameCount")
                            }
                        } else {
                            android.util.Log.w("MjpegStreamViewer", "Failed to decode bitmap frame")
                        }
                    }
                    
                    bufferedStream.close()
                    android.util.Log.d("MjpegStreamViewer", "Stream ended after $frameCount frames")
                }
                
                inputStream.close()
                connection.disconnect()
                
            } catch (e: Exception) {
                android.util.Log.e("MjpegStreamViewer", "Stream error: ${e.message}")
                withContext(Dispatchers.Main) {
                    onError("Stream error: ${e.message}")
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isStreaming = false
        }
    }

    currentBitmap?.let { bitmap ->
        Canvas(
            modifier = modifier.fillMaxSize()
        ) {
            drawIntoCanvas { canvas ->
                val canvasWidth = size.width
                val canvasHeight = size.height
                val bitmapWidth = bitmap.width.toFloat()
                val bitmapHeight = bitmap.height.toFloat()
                
                // Calculate scale to fill the entire canvas
                val scaleX = canvasWidth / bitmapWidth
                val scaleY = canvasHeight / bitmapHeight
                val scale = maxOf(scaleX, scaleY)
                
                // Calculate scaled dimensions
                val scaledWidth = bitmapWidth * scale
                val scaledHeight = bitmapHeight * scale
                
                // Calculate position to center the scaled bitmap
                val left = (canvasWidth - scaledWidth) / 2
                val top = (canvasHeight - scaledHeight) / 2
                
                // Create a scaled version of the bitmap
                val scaledBitmap = if (scale != 1f) {
                    Bitmap.createScaledBitmap(bitmap, scaledWidth.toInt(), scaledHeight.toInt(), true)
                } else {
                    bitmap
                }
                
                // Draw the scaled and centered bitmap
                canvas.drawImage(
                    scaledBitmap.asImageBitmap(),
                    androidx.compose.ui.geometry.Offset(left, top),
                    androidx.compose.ui.graphics.Paint()
                )
                
                // Clean up scaled bitmap if it's a copy
                if (scaledBitmap != bitmap) {
                    scaledBitmap.recycle()
                }
            }
        }
    } ?: run {
        // Draw a placeholder when no bitmap is available
        Canvas(
            modifier = modifier.fillMaxSize()
        ) {
            drawIntoCanvas { canvas ->
                canvas.drawRect(
                    androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height),
                    androidx.compose.ui.graphics.Paint().also {
                        it.color = androidx.compose.ui.graphics.Color.Black
                    }
                )
            }
        }
    }
}

/** Scans byte-by-byte until the two-byte marker [b1],[b2] is found, or EOF. */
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
    // Prepend the SOI marker that was already consumed by scanForMarker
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
