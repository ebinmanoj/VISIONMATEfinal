package com.example.visionmate.data

import android.util.Log

/**
 * Controls how frequently obstacle-detection alerts are spoken aloud.
 *
 * - [MINIMAL] — only new objects and objects that moved closer; longest cooldown (12 s).
 * - [NORMAL]  — new objects, distance changes, and direction changes; medium cooldown (8 s).
 * - [VERBOSE] — re-announces frequently; shortest cooldown (4 s).
 */
enum class AlertVerbosity(val cooldownMs: Long) {
    MINIMAL(12_000L),
    NORMAL(8_000L),
    VERBOSE(4_000L)
}

/**
 * Per-label alert throttle that prevents the same object from being announced repeatedly.
 * "Very near" / "very close" detections always pass through as a safety override.
 */
class AlertThrottleManager {

    private data class AlertRecord(
        val label: String,
        val distance: String,
        val direction: String,
        val timestamp: Long
    )

    private val records = mutableMapOf<String, AlertRecord>()

    companion object {
        private const val TAG = "AlertThrottle"
        private const val STALE_THRESHOLD_MS = 30_000L
    }

    /** Returns `true` if the detection should be announced via TTS. */
    fun shouldAnnounce(
        label: String,
        distance: String,
        direction: String = "",
        verbosity: AlertVerbosity = AlertVerbosity.NORMAL
    ): Boolean {
        clearStaleEntries()

        // Safety override: imminent threats always announced
        if (distance == "very close" || distance == "very near") {
            Log.d(TAG, "PASS (safety override): $label $distance")
            return true
        }

        val key = label.lowercase()
        val existing = records[key]
            ?: run {
                Log.d(TAG, "PASS (new object): $label $distance $direction")
                return true // never seen before
            }

        val elapsed = System.currentTimeMillis() - existing.timestamp

        // Distance changed — always announce (e.g. "ahead" → "close")
        if (existing.distance != distance) {
            // In MINIMAL mode, only announce if object got closer
            if (verbosity == AlertVerbosity.MINIMAL && !isCloser(existing.distance, distance)) {
                Log.d(TAG, "BLOCK (MINIMAL, not closer): $label $distance was ${existing.distance}")
                return false
            }
            Log.d(TAG, "PASS (distance changed): $label ${existing.distance} → $distance")
            return true
        }

        // Direction changed (NORMAL and VERBOSE only)
        if (verbosity != AlertVerbosity.MINIMAL && direction.isNotEmpty() &&
            existing.direction.isNotEmpty() && existing.direction != direction
        ) {
            Log.d(TAG, "PASS (direction changed): $label ${existing.direction} → $direction")
            return true
        }

        // Cooldown expired
        if (elapsed >= verbosity.cooldownMs) {
            Log.d(TAG, "PASS (cooldown expired ${elapsed}ms >= ${verbosity.cooldownMs}ms): $label")
            return true
        }

        Log.d(TAG, "BLOCK (cooldown ${elapsed}ms < ${verbosity.cooldownMs}ms): $label $distance")
        return false
    }

    /** Records that an announcement was just queued for TTS. */
    fun recordAnnouncement(label: String, distance: String, direction: String = "") {
        val key = label.lowercase()
        records[key] = AlertRecord(
            label = label,
            distance = distance,
            direction = direction,
            timestamp = System.currentTimeMillis()
        )
    }

    private fun clearStaleEntries() {
        val now = System.currentTimeMillis()
        records.entries.removeAll { now - it.value.timestamp > STALE_THRESHOLD_MS }
    }

    /** Clears all tracking state. Call when leaving a detection screen. */
    fun reset() {
        records.clear()
    }

    /** Returns `true` if [newDistance] represents a closer position than [oldDistance]. */
    private fun isCloser(oldDistance: String, newDistance: String): Boolean {
        val ranking = mapOf(
            // ObstacleDetectionScreen / VisionEngineService distance labels
            "far" to 0,
            "medium distance" to 1,
            "near" to 2,
            "very near" to 3,
            // GPSNavigationScreen distance labels
            "ahead" to 0,
            "nearby" to 1,
            "close" to 2,
            "very close" to 3
        )
        val oldRank = ranking[oldDistance] ?: 0
        val newRank = ranking[newDistance] ?: 0
        return newRank > oldRank
    }
}
