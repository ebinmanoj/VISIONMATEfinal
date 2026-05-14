package com.example.visionmate.data

/**
 * Centralised ESP32-CAM network configuration.
 * To change the ESP32 IP, update [BASE_URL] — all derived constants update automatically.
 */
object Esp32Config {

    /** Base URL (scheme + host) of the ESP32-CAM module on the local network. */
    const val BASE_URL = "http://172.27.251.1"

    const val CAPTURE_URL = "$BASE_URL/capture"
    const val STREAM_URL = "$BASE_URL/stream"
    const val ROOT_URL = "$BASE_URL/"

    /** Ordered fallback list — `/capture` first (most reliable), then MJPEG endpoints. */
    val FALLBACK_STREAM_URLS = listOf(
        CAPTURE_URL,
        STREAM_URL,
        "$BASE_URL/stream-container",
        "$BASE_URL:81/stream",
        "$BASE_URL:81/cam",
        "$BASE_URL/cam",
        "$BASE_URL/mjpeg",
        ROOT_URL
    )
}
