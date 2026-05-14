package com.example.visionmate.service

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.concurrent.Executors

/**
 * Service-owned CameraX capture used when the app is backgrounded.
 * Hands off to composable-owned [MobileCameraViewer] once the UI screen is pushed.
 */
class ServiceCameraCapture {

    companion object {
        private const val TAG = "ServiceCameraCapture"
    }

    private inner class ServiceLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    val isRunning: Boolean get() = lifecycleOwner != null

    /** Binds ImageAnalysis and starts delivering [Bitmap] frames. Must be called on main thread. */
    fun start(context: Context, onFrame: (Bitmap) -> Unit) {
        if (lifecycleOwner != null) return

        val owner = ServiceLifecycleOwner().also { lifecycleOwner = it }
        owner.registry.currentState = Lifecycle.State.RESUMED

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get().also { cameraProvider = it }
                provider.unbindAll()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                            val bitmap = imageProxyToBitmap(imageProxy)
                            if (bitmap != null) onFrame(bitmap)
                            imageProxy.close()
                        }
                    }

                provider.bindToLifecycle(
                    owner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    imageAnalysis
                )
                Log.d(TAG, "Service camera started")
            } catch (e: Exception) {
                Log.e(TAG, "Service camera start failed: ${e.message}")
                lifecycleOwner = null
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Unbinds all use-cases and destroys the lifecycle. Safe from any thread. */
    fun stop() {
        cameraProvider?.unbindAll()
        cameraProvider = null
        lifecycleOwner?.registry?.currentState = Lifecycle.State.DESTROYED
        lifecycleOwner = null
        Log.d(TAG, "Service camera stopped")
    }

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val buffer = imageProxy.planes[0].buffer
            val pixelStride = imageProxy.planes[0].pixelStride
            val rowStride = imageProxy.planes[0].rowStride
            val rowPadding = rowStride - pixelStride * imageProxy.width

            val bitmap = Bitmap.createBitmap(
                imageProxy.width + rowPadding / pixelStride,
                imageProxy.height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)

            if (rowPadding > 0) {
                Bitmap.createBitmap(bitmap, 0, 0, imageProxy.width, imageProxy.height)
            } else {
                bitmap
            }
        } catch (e: Exception) {
            Log.e(TAG, "Bitmap conversion failed: ${e.message}")
            null
        }
    }
}
