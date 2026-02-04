package com.shashi.facerecognitionrayneo

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ffalcon.mercury.android.sdk.MercurySDK
import com.ffalcon.mercury.android.sdk.touch.TempleAction
import com.ffalcon.mercury.android.sdk.ui.activity.BaseMirrorActivity
// IMPORTANT: Correct Import with typo 'wiget'
import com.ffalcon.mercury.android.sdk.ui.wiget.MirroringView
import com.shashi.facerecognitionrayneo.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class MainActivity : BaseMirrorActivity<ActivityMainBinding>() {

    enum class AppState { SCANNING, MATCH_FOUND, RECORDING, PROCESSING_AI }
    private var currentState = AppState.SCANNING

    private lateinit var ttsStreamer: ElevenLabsStreamer
    private lateinit var networkHelper: NetworkHelper
    private lateinit var openAIService: OpenAIService
    private lateinit var audioRecorder: AudioRecorder

    private var currentPersonData: JSONObject? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var lastScanTime = 0L
    private val SCAN_INTERVAL_MS = 100L
    private lateinit var scanAnimation: Animation

    private val resetHandler = Handler(Looper.getMainLooper())
    private val resetRunnable = Runnable {
        if (currentState == AppState.MATCH_FOUND) {
            ttsStreamer.stream("Timeout. Resetting.")
            startScanningMode()
        }
    }

    companion object {
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            ttsStreamer = ElevenLabsStreamer()
            networkHelper = NetworkHelper(this)
            openAIService = OpenAIService()
            audioRecorder = AudioRecorder(this)
            MercurySDK.init(application)
        } catch (e: Exception) { Log.e("RayNeo", "Init Failed", e) }

        scanAnimation = AnimationUtils.loadAnimation(this, R.anim.anim_scan)

        // 1. Configure Dual-Eye Display
        configureDualEyeDisplay()

        startScanningMode()
        listenToTempleEvents()

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)
        }
    }

    // --- DUAL EYE LOGIC ---
    private fun configureDualEyeDisplay() {
        runOnUiThread {
            // LEFT EYE: Show Mirror, Hide Source
            mBindingPair.left.apply {
                viewFinder.visibility = View.GONE
                mirrorView.visibility = View.VISIBLE
            }

            // RIGHT EYE: Show Source, Hide Mirror
            mBindingPair.right.apply {
                viewFinder.visibility = View.VISIBLE
                mirrorView.visibility = View.GONE
            }

            // LINK: Mirror Left to Right Source
            // Using the new API from SDK v0.2.3
            try {
                mBindingPair.left.mirrorView.setSource(mBindingPair.right.viewFinder)
                mBindingPair.left.mirrorView.startMirroring()
            } catch (e: Exception) {
                Log.e("RayNeo", "Mirror Error", e)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) startCamera()
            else ttsStreamer.stream("I need camera permission.")
        }
    }

    private fun startScanningMode() {
        resetHandler.removeCallbacks(resetRunnable)
        currentState = AppState.SCANNING
        currentPersonData = null

        runOnUiThread {
            mBindingPair.updateView {
                // Hide Profile & Action Bar
                cardIdentity.visibility = View.GONE
                layoutActions.visibility = View.GONE  // <--- NEW: Hide Buttons
                tvAIResponse.visibility = View.GONE

                // Show "Active" Status at top
                tvStatus.visibility = View.VISIBLE
                tvStatus.text = "SYSTEM ACTIVE // SEARCHING..."
                tvStatus.setTextColor(Color.parseColor("#00FFCC"))
                tvStatus.setBackgroundResource(R.drawable.bg_hud_action)

                // Show Neural Dots
                viewNeuralOverlay.visibility = View.VISIBLE
            }
            try { mBindingPair.left.mirrorView.startMirroring() } catch (e: Exception) {}
        }
    }

    private fun onMatchFound(data: JSONObject) {
        if (currentState != AppState.SCANNING) return
        currentState = AppState.MATCH_FOUND
        currentPersonData = data

        val name = data.optString("name", "Unknown")
        val personId = data.optString("person_id", "N/A")
        val expiryDate = data.optString("expiry_date", "--")

        runOnUiThread {
            mBindingPair.updateView {
                // Hide Dots & Top Status
                viewNeuralOverlay.visibility = View.GONE
                tvStatus.visibility = View.GONE // <--- Hide top text to clear view

                // Show Profile & Action Bar
                cardIdentity.visibility = View.VISIBLE
                layoutActions.visibility = View.VISIBLE // <--- NEW: Show Buttons

                tvName.text = name.uppercase()
                tvID.text = "PERSON ID : $personId"
                tvExpiry.text = "EXPIRY    : $expiryDate"
            }
            ttsStreamer.stream("Found $name")
            startAutoResetTimer()
        }
    }

    // Update startRecording to show "Listening" status
    private fun startRecording() {
        resetHandler.removeCallbacks(resetRunnable)
        currentState = AppState.RECORDING
        audioRecorder.startRecording()

        runOnUiThread {
            mBindingPair.updateView {
                // Show Status again for feedback
                tvStatus.visibility = View.VISIBLE
                tvStatus.text = "🎤 LISTENING..."
                tvStatus.setTextColor(Color.WHITE)
                tvStatus.setBackgroundColor(Color.RED)

                tvAIResponse.visibility = View.GONE
            }
        }
        Handler(Looper.getMainLooper()).postDelayed({ stopRecordingAndProcess() }, 4000)
    }

    private fun startAutoResetTimer() {
        resetHandler.removeCallbacks(resetRunnable)
        resetHandler.postDelayed(resetRunnable, 60000)
    }

    private fun stopRecordingAndProcess() {
        if (currentState != AppState.RECORDING) return
        currentState = AppState.PROCESSING_AI

        runOnUiThread {
            mBindingPair.updateView {
                tvStatus.text = "  THINKING...  "
                tvStatus.setTextColor(Color.YELLOW)
                tvStatus.setBackgroundColor(Color.parseColor("#EE000000"))
            }
        }

        val audioFile = audioRecorder.stopRecording()
        if (audioFile != null) {
            openAIService.transcribeAudio(audioFile, object : OpenAIService.AIResponseCallback {
                override fun onSuccess(text: String) {
                    val query = text.lowercase().trim()

                    if (query.contains("next") || query.contains("reset")) {
                        runOnUiThread {
                            ttsStreamer.stream("Scanning next")
                            startScanningMode()
                        }
                        return
                    }
                    if (query.contains("exit") || query.contains("close")) {
                        runOnUiThread {
                            ttsStreamer.stream("Goodbye")
                            finishAffinity()
                        }
                        return
                    }

                    if (currentPersonData != null) {
                        openAIService.askGPT(text, currentPersonData!!, object : OpenAIService.AIResponseCallback {
                            override fun onSuccess(answer: String) {
                                runOnUiThread {
                                    mBindingPair.updateView {
                                        tvStatus.text = "ANSWERING..."
                                        tvStatus.setTextColor(Color.CYAN)
                                        tvAIResponse.text = "\"$answer\""
                                        tvAIResponse.visibility = View.VISIBLE
                                    }
                                    ttsStreamer.stream(answer)
                                    resetToMatchState()
                                }
                            }
                            override fun onFailure(error: String) {
                                runOnUiThread { ttsStreamer.stream("I couldn't understand.") }
                                resetToMatchState()
                            }
                        })
                    }
                }
                override fun onFailure(error: String) { resetToMatchState() }
            })
        } else {
            resetToMatchState()
        }
    }

    private fun resetToMatchState() {
        currentState = AppState.MATCH_FOUND
        runOnUiThread {
            mBindingPair.updateView {
                tvStatus.text = "1-TAP: ASK | 2-TAP: NEXT | HOLD: EXIT"
                tvStatus.setTextColor(Color.GREEN)
                tvStatus.setBackgroundColor(Color.parseColor("#EE000000"))
            }
            startAutoResetTimer()
        }
    }

    private fun listenToTempleEvents() {
        lifecycleScope.launch {
            templeActionViewModel.state.collect { action ->
                when (action) {
                    is TempleAction.Click -> if (currentState == AppState.MATCH_FOUND) startRecording()
                    is TempleAction.DoubleClick -> {
                        ttsStreamer.stream("Resetting")
                        startScanningMode()
                    }
                    is TempleAction.LongClick -> {
                        ttsStreamer.stream("Exiting System")
                        finishAffinity()
                    }
                    else -> {}
                }
            }
        }
    }

    // --- CAMERA SETUP (TextureView binding) ---
    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            // Create a Preview builder
            val preview = Preview.Builder().build()

            // BIND to TextureView (Right Eye)
            preview.setSurfaceProvider { request ->
                val surfaceTexture = mBindingPair.right.viewFinder.surfaceTexture
                if (surfaceTexture != null) {
                    surfaceTexture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
                    val surface = Surface(surfaceTexture)
                    request.provideSurface(surface, ContextCompat.getMainExecutor(this)) {
                        surface.release()
                    }
                }
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            imageAnalysis.setAnalyzer(cameraExecutor) { processImage(it) }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageAnalysis)
            } catch (e: Exception) { Log.e("RayNeo", "Cam Error", e) }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processImage(image: ImageProxy) {
        val currentTime = System.currentTimeMillis()
        if (currentState != AppState.SCANNING || (currentTime - lastScanTime) < SCAN_INTERVAL_MS) {
            image.close()
            return
        }
        lastScanTime = currentTime
        val bitmap = imageProxyToBitmap(image)
        image.close()

        if (bitmap != null) {
            networkHelper.sendBitmap(bitmap, object : NetworkHelper.RecognitionCallback {
                override fun onSuccess(personData: JSONObject) {
                    onMatchFound(personData)
                }
                override fun onNoMatch() { }
                override fun onFailure(errorMsg: String) { }
            })
        }
    }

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
        } catch (e: Exception) { return null }
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        super.onDestroy()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Stop Mirroring to prevent memory leaks
        try {
            mBindingPair.left.mirrorView.stopMirroring()
        } catch(e: Exception) {}

        resetHandler.removeCallbacks(resetRunnable)
        cameraExecutor.shutdown()
        ttsStreamer.shutdown()
    }
}