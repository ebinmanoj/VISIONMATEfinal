package com.example.visionmate.screens

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import com.example.visionmate.components.MjpegStreamViewer
import com.example.visionmate.components.MobileCameraViewer
import com.example.visionmate.data.Esp32Config
import com.example.visionmate.ui.theme.*

/**
 * Composable helper that performs a background HTTP HEAD request to [esp32Url] and
 * returns a [State]<[Boolean]> indicating whether the ESP32 server is reachable.
 *
 * The check uses a [LaunchedEffect] keyed on [esp32Url] so it re-runs automatically
 * if the URL changes. A 5-second connect and read timeout prevents indefinite blocking.
 * The result is `true` when the HTTP response code is in the 2xx–3xx range.
 *
 * @param esp32Url  The base URL of the ESP32-CAM server (e.g. `"http://172.27.251.1/"`).
 * @return          A [State] that holds `true` once a successful connection is confirmed.
 */
@Composable
fun checkEsp32Connectivity(esp32Url: String): State<Boolean> {
    val isConnected = remember { mutableStateOf(false) }

    LaunchedEffect(esp32Url) {
        withContext(Dispatchers.IO) {
            try {
                val url = URL(esp32Url)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "HEAD"
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                val responseCode = connection.responseCode
                isConnected.value = responseCode in 200..399
                android.util.Log.d("CameraStream", "ESP32 connectivity check: $responseCode")
            } catch (e: Exception) {
                isConnected.value = false
                android.util.Log.e("CameraStream", "ESP32 connectivity failed: ${e.message}")
            }
        }
    }

    return isConnected
}

/**
 * Top-level camera monitor screen that routes to either a phone-camera or an
 * ESP32-camera viewer based on [GlobalSettingsState.settings.cameraSource].
 *
 * | Camera source           | Nested composable            |
 * |-------------------------|------------------------------|
 * | [CameraSource.MOBILE_CAMERA] | [MobileCameraStreamContent] |
 * | [CameraSource.ESP32_CAMERA]  | [Esp32CameraStreamContent]  |
 *
 * @param onBackClick Called by both nested composables to pop the back stack.
 * @param esp32Url    Base URL of the ESP32-CAM server, defaulting to `"http://172.27.251.1/"`.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CameraStreamScreen(
    onBackClick: () -> Unit,
    cameraReady: Boolean = true,
    esp32Url: String = Esp32Config.ROOT_URL
) {
    val cameraSource = GlobalSettingsState.settings.cameraSource

    if (cameraSource == CameraSource.MOBILE_CAMERA) {
        MobileCameraStreamContent(onBackClick = onBackClick, cameraReady = cameraReady)
    } else {
        Esp32CameraStreamContent(onBackClick = onBackClick, esp32Url = esp32Url)
    }
}

/**
 * Full-screen live-preview composable for the device's built-in camera.
 *
 * Uses [MobileCameraViewer] for the CameraX preview. A floating back button is anchored
 * to the bottom-start corner, and a "Mobile Camera" status badge is shown in the top-end
 * corner with a green indicator dot.
 *
 * @param onBackClick Called when the user taps the floating back button.
 */
@Composable
private fun MobileCameraStreamContent(onBackClick: () -> Unit, cameraReady: Boolean = true) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        MobileCameraViewer(
            modifier = Modifier.fillMaxSize(),
            cameraReady = cameraReady,
            onError = { error ->
                android.util.Log.e("CameraStream", "Mobile camera error: $error")
            }
        )

        // Floating back button
        IconButton(
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
                .clip(CircleShape)
                .background(DarkCard.copy(alpha = 0.8f))
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextWhite
            )
        }

        // Camera source label
        Card(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 48.dp, end = 16.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = DarkCard.copy(alpha = 0.85f)
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(StatusGreen)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Mobile Camera",
                    color = TextWhite,
                    fontSize = 12.sp
                )
            }
        }
    }
}

/**
 * Full-screen viewer for an ESP32-CAM MJPEG stream with automatic URL fallback.
 *
 * ### Connection flow
 * 1. On first composition a **diagnostic screen** is shown while [checkEsp32Connectivity]
 *    performs a background HEAD request to [esp32Url].
 * 2. The user can dismiss the diagnostic and try to connect; the viewer cycles through
 *    [fallbackStreamUrls] (13 common ESP32 endpoint paths) via [currentStreamIndex].
 * 3. When a stream URL succeeds, [MjpegStreamViewer] renders the live frames.
 * 4. If all URLs fail, an error state is displayed.
 *
 * The fallback URL list includes common ESP32-CAM endpoints:
 * `/stream`, `/stream-container`, `/capture`, `:81/stream`, `:81/cam`, `/cam`, `/mjpeg`, `/`.
 *
 * @param onBackClick Called when the user taps the back button.
 * @param esp32Url    Base URL of the ESP32-CAM server (default `"http://172.27.251.1/"`).
 */
@Composable
private fun Esp32CameraStreamContent(
    onBackClick: () -> Unit,
    esp32Url: String
) {
    var isLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var showDiagnostic by remember { mutableStateOf(true) }
    var currentStreamIndex by remember { mutableStateOf(0) }
    val isConnected = checkEsp32Connectivity(esp32Url)

    val fallbackStreamUrls = Esp32Config.FALLBACK_STREAM_URLS

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        if (showDiagnostic) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "ESP32 Camera Diagnostic",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = CyanAccent
                )
                Spacer(modifier = Modifier.height(24.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCardVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .border(1.dp, DarkBorder, RoundedCornerShape(16.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "Connection Status",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextWhite
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (isConnected.value) StatusGreen else StatusRed)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isConnected.value) "Connected to $esp32Url" else "Cannot reach $esp32Url",
                                fontSize = 13.sp,
                                color = if (isConnected.value) StatusGreen else StatusRed
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Troubleshooting:", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextWhite)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("1. Ensure ESP32 is powered on", fontSize = 13.sp, color = TextSecondary)
                        Text("2. Check WiFi connection", fontSize = 13.sp, color = TextSecondary)
                        Text("3. Verify ESP32 IP address", fontSize = 13.sp, color = TextSecondary)
                        Text("4. Try common URLs:", fontSize = 13.sp, color = TextSecondary)

                        Spacer(modifier = Modifier.height(8.dp))
                        Column(modifier = Modifier.padding(start = 12.dp)) {
                            Text("http://192.168.4.1/", fontSize = 12.sp, color = TextTertiary)
                            Text("http://192.168.1.1/", fontSize = 12.sp, color = TextTertiary)
                            Text("http://10.0.0.1/", fontSize = 12.sp, color = TextTertiary)
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Stream Endpoints:", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextWhite)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("/stream, /cam, /mjpeg", fontSize = 12.sp, color = TextTertiary)
                        Text(":81/stream (common port)", fontSize = 12.sp, color = TextTertiary)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        onClick = { showDiagnostic = false },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyanAccent,
                            contentColor = DarkBackground
                        )
                    ) {
                        Text("Start Stream", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onBackClick,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                        border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                            brush = Brush.linearGradient(listOf(DarkBorder, DarkBorder))
                        )
                    ) {
                        Text("Back")
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                val streamUrl = fallbackStreamUrls.getOrNull(currentStreamIndex) ?: fallbackStreamUrls.first()

                MjpegStreamViewer(
                    streamUrl = streamUrl,
                    modifier = Modifier.fillMaxSize(),
                    onError = { error ->
                        hasError = true
                        android.util.Log.e("CameraStream", "MJPEG Stream Error: $error")

                        if (currentStreamIndex < fallbackStreamUrls.size - 1) {
                            currentStreamIndex++
                            hasError = false
                            android.util.Log.d("CameraStream", "Trying fallback URL: ${fallbackStreamUrls[currentStreamIndex]}")
                        }
                    }
                )
                isLoading = false

                LaunchedEffect(streamUrl) {
                    android.util.Log.d("CameraStream", "Attempting stream URL: $streamUrl")
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DarkBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(48.dp),
                                color = CyanAccent
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Connecting to ESP32 Camera...",
                                fontSize = 16.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }

                if (hasError) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DarkBackground.copy(alpha = 0.9f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Connection Error",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = StatusRed
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Cannot reach ESP32 at:\n$esp32Url",
                                fontSize = 14.sp,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = {
                                    hasError = false
                                    showDiagnostic = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CyanAccent,
                                    contentColor = DarkBackground
                                )
                            ) {
                                Text("Back to Diagnostic", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Floating controls
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DarkCard.copy(alpha = 0.8f))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextWhite)
                    }
                    IconButton(
                        onClick = { showDiagnostic = true },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DarkCard.copy(alpha = 0.8f))
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Diagnostic", tint = CyanAccent)
                    }
                }
            }
        }
    }
}
