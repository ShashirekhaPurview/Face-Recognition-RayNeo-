package com.shashi.facerecognitionrayneo

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ffalcon.mercury.android.sdk.MercurySDK
import com.ffalcon.mercury.android.sdk.touch.TempleAction
import com.ffalcon.mercury.android.sdk.ui.activity.BaseMirrorActivity
import com.shashi.facerecognitionrayneo.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class MainActivity : BaseMirrorActivity<ActivityMainBinding>() {

    private val USER_EMAIL = "shashirekha.y@purviewservices.com"
    private val SCAN_INTERVAL_MS = 500L

    // Changed: Using ElevenLabs Streamer instead of TTSHelper
    private lateinit var ttsStreamer: ElevenLabsStreamer
    private lateinit var networkHelper: NetworkHelper

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var lastScanTime = 0L
    private var isProcessing = false
    private var lastSpokenName = ""

    // Animation Object
    private lateinit var scanAnimation: Animation

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize ElevenLabs Streamer
        ttsStreamer = ElevenLabsStreamer()
        networkHelper = NetworkHelper(this)

        try { MercurySDK.init(application) } catch (e: Exception) {}

        // Load the animation
        scanAnimation = AnimationUtils.loadAnimation(this, R.anim.anim_scan)

        // Start Scanning UI
        startScanningUI()

        listenToTempleEvents()

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 10)
        }
    }

    private fun startScanningUI() {
        mBindingPair.updateView {
            tvStatus.text = "SCANNING..."
            tvStatus.setTextColor(Color.parseColor("#00FFCC"))

            // Hide ID Card
            cardIdentity.visibility = View.GONE

            // Start the Scan Line Animation
            if (viewScanLine.visibility != View.VISIBLE) {
                viewScanLine.visibility = View.VISIBLE
                viewScanLine.startAnimation(scanAnimation)
            }
        }
    }

    private fun stopScanningUI(name: String) {
        mBindingPair.updateView {
            // Stop animation and hide line to clear view for the ID card
            viewScanLine.clearAnimation()
            viewScanLine.visibility = View.GONE

            // Show ID Card
            cardIdentity.visibility = View.VISIBLE
            tvName.text = name.uppercase()
            tvStatus.text = "MATCH CONFIRMED"
            tvStatus.setTextColor(Color.GREEN)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            // 1. Setup Preview (Video Feed)
            val preview = Preview.Builder().build().also {
                // We bind it to the right eye temporarily
                it.setSurfaceProvider(mBindingPair.right.viewFinder.surfaceProvider)
            }

            // 2. Setup Analysis
            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                processImage(imageProxy)
            }

            try {
                cameraProvider.unbindAll()
                // Bind Preview AND Analysis
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )

                // IMPORTANT: Hide the video view to make it transparent (True AR)
                runOnUiThread {
                    mBindingPair.updateView {
                        viewFinder.visibility = View.INVISIBLE
                    }
                }

            } catch (exc: Exception) {
                Log.e("RayNeo", "Camera bind failed", exc)
            }

        }, ContextCompat.getMainExecutor(this))
    }

    private fun processImage(image: ImageProxy) {
        val currentTime = System.currentTimeMillis()

        if (isProcessing || (currentTime - lastScanTime) < SCAN_INTERVAL_MS) {
            image.close()
            return
        }

        isProcessing = true
        lastScanTime = currentTime

        val bitmap = imageProxyToBitmap(image)
        image.close()

        if (bitmap != null) {
            networkHelper.sendBitmap(bitmap, USER_EMAIL, object : NetworkHelper.RecognitionCallback {
                override fun onSuccess(resultText: String) {
                    isProcessing = false

                    runOnUiThread {
                        if (resultText.contains("No Face", ignoreCase = true) || resultText.contains("Unknown", ignoreCase = true)) {
                            // Reset if needed
                            if (lastSpokenName.isNotEmpty()) lastSpokenName = ""

                            // If we aren't already scanning, restart the UI
                            if (mBindingPair.left.tvStatus.text != "SCANNING...") {
                                startScanningUI()
                            }

                        } else {
                            // Face Found
                            stopScanningUI(resultText)

                            if (lastSpokenName != resultText) {
                                // CHANGED: Stream audio instead of speak
                                ttsStreamer.stream(" $resultText")
                                lastSpokenName = resultText
                            }
                        }
                    }
                }

                override fun onFailure(errorMsg: String) {
                    isProcessing = false
                }
            })
        } else {
            isProcessing = false
        }
    }

    // Helper functions
    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        try {
            val yBuffer = image.planes[0].buffer
            val uBuffer = image.planes[1].buffer
            val vBuffer = image.planes[2].buffer

            val ySize = yBuffer.remaining()
            val uSize = uBuffer.remaining()
            val vSize = vBuffer.remaining()

            val nv21 = ByteArray(ySize + uSize + vSize)

            yBuffer.get(nv21, 0, ySize)
            vBuffer.get(nv21, ySize, vSize)
            uBuffer.get(nv21, ySize + vSize, uSize)

            val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            val out = ByteArrayOutputStream()

            yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 50, out)
            val imageBytes = out.toByteArray()

            return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        } catch (e: Exception) {
            return null
        }
    }

    private fun listenToTempleEvents() {
        lifecycleScope.launch {
            templeActionViewModel.state.collect { action ->
                if (action is TempleAction.DoubleClick) {
                    ttsStreamer.stream("Exiting System")
                    finish()
                }
            }
        }
    }

    private fun allPermissionsGranted() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        ttsStreamer.shutdown() // Shutdown streamer
    }
}