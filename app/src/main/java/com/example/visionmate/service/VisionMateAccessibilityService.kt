package com.example.visionmate.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility service for global hardware-key interception (even when locked/backgrounded).
 * - Long press Volume Up (~800 ms) → SOS
 * - Earphone single/double/triple tap → voice command / cycle mode / toggle camera
 * - Media Next/Previous → cycle mode / SOS
 */
class VisionMateAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "VMAccessibility"
        private const val LONG_PRESS_MS = 800L
        private const val SOS_COOLDOWN_MS = 10_000L
        private const val TAP_TIMEOUT_MS = 400L

        /** Set by VisionEngineService.onCreate(), cleared in onDestroy(). */
        @Volatile
        var engineService: VisionEngineService? = null
    }

    private var volumeUpPressed = false
    private var sosCooldownUntil = 0L

    // Multi-tap earphone button detection
    private var tapCount = 0
    private val tapHandler = Handler(Looper.getMainLooper())
    private val tapProcessRunnable = Runnable {
        val count = tapCount
        tapCount = 0
        Log.d(TAG, "Earphone tap(s): $count")
        when {
            count == 1 -> {
                Log.d(TAG, "Single tap → voice command")
                engineService?.activateVoiceCommand()
            }
            count == 2 -> {
                Log.d(TAG, "Double tap → cycle mode")
                engineService?.cycleMode()
            }
            else -> {
                Log.d(TAG, "Triple tap → toggle camera source")
                engineService?.toggleCameraSource()
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val sosTriggerRunnable = Runnable {
        val now = System.currentTimeMillis()
        if (now >= sosCooldownUntil) {
            Log.d(TAG, "Volume-up long press → SOS")
            sosCooldownUntil = now + SOS_COOLDOWN_MS
            engineService?.triggerSos()
        }
        volumeUpPressed = false
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility service connected")

        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> handleVolumeUp(event)
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> handleEarphoneTap(event)
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (event.action == KeyEvent.ACTION_UP) {
                    Log.d(TAG, "Media Next → cycle mode")
                    engineService?.cycleMode()
                    true
                } else false
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (event.action == KeyEvent.ACTION_UP) {
                    Log.d(TAG, "Media Previous → SOS")
                    engineService?.triggerSos()
                    true
                } else false
            }
            else -> false
        }
    }

    private fun handleVolumeUp(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && !volumeUpPressed) {
                    volumeUpPressed = true
                    Log.d(TAG, "Volume-up DOWN — scheduling long-press SOS in ${LONG_PRESS_MS}ms")
                    handler.postDelayed(sosTriggerRunnable, LONG_PRESS_MS)
                    false
                } else {
                    volumeUpPressed
                }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(sosTriggerRunnable)
                volumeUpPressed = false
                false
            }
            else -> false
        }
    }

    private fun handleEarphoneTap(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_UP) return false
        tapCount++
        tapHandler.removeCallbacks(tapProcessRunnable)
        tapHandler.postDelayed(tapProcessRunnable, TAP_TIMEOUT_MS)
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Required override — no-op for our use case
    }

    override fun onInterrupt() {
        // Required override — no-op
    }

    override fun onDestroy() {
        handler.removeCallbacks(sosTriggerRunnable)
        tapHandler.removeCallbacks(tapProcessRunnable)
        Log.d(TAG, "Accessibility service destroyed")
        super.onDestroy()
    }
}
