package com.example.visionmate.data

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import com.example.visionmate.BuildConfig
import kotlinx.coroutines.*
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Singleton performance measurement utility. Records timestamped metrics to CSV files
 * in `getExternalFilesDir("perf")/`. All logging is guarded by [BuildConfig.DEBUG].
 */
object PerformanceTracker {

    private const val TAG = "VisionMatePerf"
    private const val FLUSH_INTERVAL_MS = 5000L
    private const val FPS_WINDOW_MS = 5000L

    enum class Feature { OBSTACLE_DETECTION, OCR_TEXT_RECOGNITION, GPS_NAVIGATION }

    private var currentFeature: Feature? = null
    private var sessionTag: String = ""
    private var sessionId: String = ""
    private var sessionStartTime: Long = 0L

    private var perfDir: File? = null
    private var initialized = false

    private val obstacleLatencyQueue = ConcurrentLinkedQueue<String>()
    private val ocrLatencyQueue = ConcurrentLinkedQueue<String>()
    private val gpsLatencyQueue = ConcurrentLinkedQueue<String>()
    private val fpsQueue = ConcurrentLinkedQueue<String>()
    private val powerQueue = ConcurrentLinkedQueue<String>()

    private val frameTimestamps = mutableListOf<Long>()

    private var flushJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var batteryManager: BatteryManager? = null

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)

    /** Must be called before any logging. Safe to call multiple times. */
    fun init(context: Context) {
        if (!BuildConfig.DEBUG || initialized) return
        try {
            perfDir = File(context.getExternalFilesDir(null), "perf").also { it.mkdirs() }
            batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            initialized = true
            ensureCsvHeaders()
            Log.i(TAG, "Initialized. Output dir: ${perfDir?.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Init failed", e)
        }
    }

    fun startSession(feature: Feature, tag: String = "") {
        if (!BuildConfig.DEBUG || !initialized) return
        currentFeature = feature
        sessionTag = tag
        sessionId = "${feature.name}_${System.currentTimeMillis()}"
        sessionStartTime = SystemClock.elapsedRealtime()
        frameTimestamps.clear()

        flushJob?.cancel()
        flushJob = scope.launch {
            while (isActive) {
                delay(FLUSH_INTERVAL_MS)
                flushAllQueues()
            }
        }
        Log.i(TAG, "Session started: $sessionId (tag=$tag)")
    }

    fun stopSession() {
        if (!BuildConfig.DEBUG || !initialized) return
        flushJob?.cancel()
        flushJob = null
        scope.launch { flushAllQueues() }

        val durationSec = (SystemClock.elapsedRealtime() - sessionStartTime) / 1000.0
        Log.i(TAG, "Session stopped: $sessionId (duration=${String.format("%.1f", durationSec)}s)")

        currentFeature = null
        sessionTag = ""
        sessionId = ""
    }

    // ─── Logging Methods ───────────────────────────────────────────────

    fun logObstacleInference(inferenceMs: Long, labelsDetected: Int, topLabel: String, topConfidence: Float, distanceCategory: String) {
        if (!BuildConfig.DEBUG || !initialized) return
        val row = "${now()},${sessionId},${sessionTag},${inferenceMs},${labelsDetected}," +
                "${sanitizeCsv(topLabel)},${String.format("%.3f", topConfidence)},${sanitizeCsv(distanceCategory)}"
        obstacleLatencyQueue.add(row)
        Log.d(TAG, "Obstacle inference: ${inferenceMs}ms, label=$topLabel (${(topConfidence*100).toInt()}%), dist=$distanceCategory")
    }

    fun logObstacleEndToEnd(e2eMs: Long, labelsAnnounced: Int) {
        if (!BuildConfig.DEBUG || !initialized) return
        val row = "${now()},${sessionId},${sessionTag},${e2eMs},${labelsAnnounced}"
        obstacleLatencyQueue.add("E2E,$row")
        Log.d(TAG, "Obstacle E2E: ${e2eMs}ms, announced=$labelsAnnounced")
    }

    fun logOcrInference(inferenceMs: Long, charsRecognized: Int, textPreview: String) {
        if (!BuildConfig.DEBUG || !initialized) return
        val preview = sanitizeCsv(textPreview.take(100))
        val row = "${now()},${sessionId},${sessionTag},${inferenceMs},${charsRecognized},${preview}"
        ocrLatencyQueue.add(row)
        Log.d(TAG, "OCR inference: ${inferenceMs}ms, chars=$charsRecognized")
    }

    fun logOcrEndToEnd(e2eMs: Long, charsRecognized: Int) {
        if (!BuildConfig.DEBUG || !initialized) return
        val row = "${now()},${sessionId},${sessionTag},${e2eMs},${charsRecognized}"
        ocrLatencyQueue.add("E2E,$row")
        Log.d(TAG, "OCR E2E: ${e2eMs}ms, chars=$charsRecognized")
    }

    fun logGpsEvent(eventType: String, latencyMs: Long, apiProvider: String = "", detail: String = "") {
        if (!BuildConfig.DEBUG || !initialized) return
        val row = "${now()},${sessionId},${sessionTag},${sanitizeCsv(eventType)},${latencyMs},${sanitizeCsv(apiProvider)},${sanitizeCsv(detail)}"
        gpsLatencyQueue.add(row)
        Log.d(TAG, "GPS $eventType: ${latencyMs}ms${if (apiProvider.isNotEmpty()) " ($apiProvider)" else ""}")
    }

    fun logFrameProcessed(feature: Feature) {
        if (!BuildConfig.DEBUG || !initialized) return
        val now = SystemClock.elapsedRealtime()
        synchronized(frameTimestamps) {
            frameTimestamps.add(now)
            val cutoff = now - FPS_WINDOW_MS
            frameTimestamps.removeAll { it < cutoff }
            val fps = if (frameTimestamps.size > 1) {
                val windowMs = frameTimestamps.last() - frameTimestamps.first()
                if (windowMs > 0) (frameTimestamps.size - 1) * 1000.0 / windowMs else 0.0
            } else 0.0
            val row = "${now()},${sessionId},${sessionTag},${feature.name},${frameTimestamps.size},${String.format("%.1f", FPS_WINDOW_MS / 1000.0)},${String.format("%.2f", fps)}"
            fpsQueue.add(row)
        }
    }

    /** Not all devices report CURRENT_NOW accurately — value may be 0 on some hardware. */
    fun samplePowerDraw(feature: Feature) {
        if (!BuildConfig.DEBUG || !initialized) return
        val bm = batteryManager ?: return
        val currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val batteryPct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val row = "${now()},${sessionId},${sessionTag},${feature.name},${currentUa},${batteryPct}"
        powerQueue.add(row)
        Log.d(TAG, "Power: ${currentUa}uA, battery=${batteryPct}%")
    }

    // ─── Helpers ────────────────────────────────────────────────────────

    fun startTimer(): Long = SystemClock.elapsedRealtime()
    fun elapsed(startTime: Long): Long = SystemClock.elapsedRealtime() - startTime

    private fun now(): String = dateFormat.format(Date())

    private fun sanitizeCsv(value: String): String =
        "\"${value.replace("\"", "\"\"").replace("\n", " ").replace("\r", "")}\""

    private fun ensureCsvHeaders() {
        val dir = perfDir ?: return
        writeHeaderIfNew(File(dir, "obstacle_latency.csv"),
            "timestamp,session_id,session_tag,inference_ms,labels_detected,top_label,top_confidence,distance_category")
        writeHeaderIfNew(File(dir, "ocr_latency.csv"),
            "timestamp,session_id,session_tag,inference_ms,chars_recognized,text_preview")
        writeHeaderIfNew(File(dir, "gps_latency.csv"),
            "timestamp,session_id,session_tag,event_type,latency_ms,api_provider,detail")
        writeHeaderIfNew(File(dir, "fps_log.csv"),
            "timestamp,session_id,session_tag,feature,frames_in_window,window_seconds,effective_fps")
        writeHeaderIfNew(File(dir, "power_draw.csv"),
            "timestamp,session_id,session_tag,feature,current_ua,battery_pct")
    }

    private fun writeHeaderIfNew(file: File, header: String) {
        if (!file.exists()) {
            file.writeText(header + "\n")
        }
    }

    private suspend fun flushAllQueues() = withContext(Dispatchers.IO) {
        val dir = perfDir ?: return@withContext
        flushQueue(obstacleLatencyQueue, File(dir, "obstacle_latency.csv"))
        flushQueue(ocrLatencyQueue, File(dir, "ocr_latency.csv"))
        flushQueue(gpsLatencyQueue, File(dir, "gps_latency.csv"))
        flushQueue(fpsQueue, File(dir, "fps_log.csv"))
        flushQueue(powerQueue, File(dir, "power_draw.csv"))
    }

    private fun flushQueue(queue: ConcurrentLinkedQueue<String>, file: File) {
        if (queue.isEmpty()) return
        try {
            PrintWriter(FileWriter(file, true)).use { writer ->
                var row = queue.poll()
                while (row != null) {
                    writer.println(row)
                    row = queue.poll()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Flush failed for ${file.name}", e)
        }
    }
}
