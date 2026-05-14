package com.example.visionmate.service

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.WindowManager
import java.util.Locale

/**
 * Transparent trampoline Activity for [SpeechRecognizer].
 * Android requires a visible window for speech recognition — a background Service has no window,
 * causing ERROR_CLIENT (error 10). This invisible Activity satisfies that requirement.
 */
class VoiceInputActivity : Activity() {

    companion object {
        private const val TAG = "VoiceInputActivity"
    }

    private var speechRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Show over lock screen and turn screen on for immediate audio feedback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
    }

    override fun onResume() {
        super.onResume()
        startListening()
    }

    private fun startListening() {
        if (VisionEngineService.voiceResultCallback == null) {
            Log.w(TAG, "voiceResultCallback is null — service may have been stopped")
            finish()
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "Speech recognition not available on this device")
            val errCb = VisionEngineService.voiceErrorCallback
            VisionEngineService.voiceResultCallback = null
            VisionEngineService.voiceErrorCallback = null
            errCb?.invoke()
            finish()
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "Ready for speech")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                Log.w(TAG, "Speech recognition error: $error")
                val errCb = VisionEngineService.voiceErrorCallback
                VisionEngineService.voiceResultCallback = null
                VisionEngineService.voiceErrorCallback = null
                errCb?.invoke()
                finishAndCleanUp()
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val command = matches[0].lowercase()
                    Log.d(TAG, "Voice command: $command")
                    val resCb = VisionEngineService.voiceResultCallback
                    VisionEngineService.voiceResultCallback = null
                    VisionEngineService.voiceErrorCallback = null
                    resCb?.invoke(command)
                }
                finishAndCleanUp()
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        speechRecognizer?.startListening(intent)
    }

    private fun finishAndCleanUp() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        finish()
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        // Clear callbacks so the service does not hold stale lambdas
        VisionEngineService.voiceResultCallback = null
        VisionEngineService.voiceErrorCallback = null
        super.onDestroy()
    }
}
