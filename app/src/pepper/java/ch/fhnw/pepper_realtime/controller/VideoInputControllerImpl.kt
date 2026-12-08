package ch.fhnw.pepper_realtime.controller

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import ch.fhnw.pepper_realtime.network.RealtimeSessionManager
import ch.fhnw.pepper_realtime.ui.ChatActivity
import com.aldebaran.qi.sdk.QiContext
import com.aldebaran.qi.sdk.`object`.camera.TakePicture
import com.aldebaran.qi.sdk.builder.TakePictureBuilder
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pepper implementation of VideoInputController.
 * Uses the head camera daemon, with QiSDK capture for directed views or unavailable frames.
 *
 * Captures frames at 1 FPS and sends them via realtimeInput.video format.
 */
@ActivityScoped
class VideoInputControllerImpl @Inject constructor(
    @ActivityContext private val context: Context,
    private val sessionManager: RealtimeSessionManager
) : VideoInputController {

    companion object {
        private const val TAG = "VideoInputController[Pepper]"
        private const val JPEG_QUALITY = 70
    }

    private val _isStreaming = MutableStateFlow(false)
    override val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _currentFrame = MutableStateFlow<Bitmap?>(null)
    override val currentFrame: StateFlow<Bitmap?> = _currentFrame.asStateFlow()

    // Streaming loop
    private var streamingJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gazeFrames = GazeFrameRequests()

    override suspend fun awaitNextGazeFrame(): String? = gazeFrames.awaitNext(5000)

    private fun setStreaming(active: Boolean) {
        gazeFrames.setActive(active)
        sessionManager.setCameraStreaming(active)
        _isStreaming.value = active
    }

    override fun startStreaming(): Boolean {
        if (_isStreaming.value) {
            Log.w(TAG, "Video streaming already active")
            return true
        }

        // Get QiContext from ChatActivity
        val activity = context as? ChatActivity
        if (activity == null) {
            Log.e(TAG, "Cannot start streaming - not a ChatActivity context")
            return false
        }

        val robotContext = activity.getQiContext()
        if (robotContext == null) {
            Log.e(TAG, "Cannot start streaming - no robot context available")
            return false
        }

        // Check WebSocket connection
        if (!sessionManager.isConnected) {
            Log.e(TAG, "WebSocket not connected")
            return false
        }

        Log.i(TAG, "Starting video streaming at 1 FPS using Pepper's head camera")

        // Set streaming state and start the loop (TakePicture will be built on IO thread)
        setStreaming(true)
        startStreamingLoop(robotContext as QiContext)
        return true
    }

    private fun startStreamingLoop(qiContext: QiContext) {
        streamingJob = serviceScope.launch {
            Log.i(TAG, "Streaming loop started")
            
            val head = HeadVideoClient()
            val action by lazy { TakePictureBuilder.with(qiContext).build() }
            
            while (isActive && _isStreaming.value) {
                val start = SystemClock.elapsedRealtime()
                try {
                    val requests = gazeFrames.beginningCapture()
                    val frame = head.next(directed = requests.isNotEmpty())
                    ensureActive()
                    if (frame == null || !sendHeadFrame(frame, start)) {
                        if (frame != null) head.backOff()
                        captureAndSendFrame(action, start, requests)
                    }
                } catch (e: CancellationException) {
                    Log.d(TAG, "Streaming loop cancelled")
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "Error in streaming loop", e)
                }
                
                delay(PepperStreamFrame.delayAfter(SystemClock.elapsedRealtime() - start))
            }
            
            Log.i(TAG, "Streaming loop ended")
        }
    }

    private suspend fun sendHeadFrame(frame: HeadVideoFrame, start: Long): Boolean {
        val fetched = SystemClock.elapsedRealtime()
        val jpeg = frame.jpeg
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outMimeType != "image/jpeg" || bounds.outWidth !in 1..PepperStreamFrame.MAX_DIMENSION ||
            bounds.outHeight !in 1..PepperStreamFrame.MAX_DIMENSION) return false
        val preview = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return false
        val base64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        currentCoroutineContext().ensureActive()
        _currentFrame.value = preview
        val sent = sessionManager.sendGoogleMediaFrame(base64, "image/jpeg")
        Log.d("VideoTiming", "source=head start_ms=$start fetch_ms=${fetched - start} " +
            "head_frame_age_ms=${frame.frameAgeMs ?: "na"} head_cache_age_ms=${frame.cacheAgeMs ?: "na"} " +
            "total_ms=${SystemClock.elapsedRealtime() - start} sent=$sent")
        // A failed WebSocket send does not warrant taking a second picture.
        return true
    }

    private suspend fun captureAndSendFrame(action: TakePicture, start: Long, requests: List<CompletableDeferred<String?>>) {
        val captureStart = SystemClock.elapsedRealtime()
        val handle = action.run()
        val captured = SystemClock.elapsedRealtime()
        currentCoroutineContext().ensureActive()
        val buffer = handle.image.value.data
        buffer.rewind()
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val copied = SystemClock.elapsedRealtime()

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = PepperStreamFrame.sampleSize(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (bitmap == null) {
            Log.w(TAG, "Could not decode camera frame")
            return
        }
        val decoded = SystemClock.elapsedRealtime()
        val optimized = optimizeBitmap(bitmap, PepperStreamFrame.MAX_DIMENSION)
        val jpeg = ByteArrayOutputStream().use { output ->
            check(optimized.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output))
            output.toByteArray()
        }
        val base64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        currentCoroutineContext().ensureActive()
        _currentFrame.value = optimized
        val route = when {
            gazeFrames.deliver(requests, base64) -> "gaze"
            sessionManager.sendGoogleMediaFrame(base64, "image/jpeg") -> "video"
            else -> "not_sent"
        }
        val end = SystemClock.elapsedRealtime()
        Log.d("VideoTiming", "source=qisdk start_ms=$start capture_ms=${captured - captureStart} copy_ms=${copied - captured} " +
            "decode_ms=${decoded - copied} prepare_send_ms=${end - decoded} total_ms=${end - start} " +
            "sample=${options.inSampleSize} output=${optimized.width}x${optimized.height} route=$route")
    }

    /**
     * Optimize bitmap by scaling down while maintaining aspect ratio
     */
    private fun optimizeBitmap(original: Bitmap, maxSize: Int): Bitmap {
        val width = original.width
        val height = original.height

        if (width <= maxSize && height <= maxSize) {
            return original
        }

        val scale = min(maxSize.toFloat() / width, maxSize.toFloat() / height)
        val newWidth = (width * scale).roundToInt()
        val newHeight = (height * scale).roundToInt()

        Log.d(TAG, "Optimizing bitmap: ${width}x$height → ${newWidth}x$newHeight")

        return Bitmap.createScaledBitmap(original, newWidth, newHeight, true)
    }

    override fun stopStreaming() {
        if (!_isStreaming.value) return

        Log.i(TAG, "Stopping video streaming")
        setStreaming(false)

        // Cancel streaming job
        streamingJob?.cancel()
        streamingJob = null

        // Clear preview frame
        _currentFrame.value = null
    }

    override fun toggleStreaming(): Boolean {
        return if (_isStreaming.value) {
            stopStreaming()
            false
        } else {
            startStreaming()
        }
    }

    override fun shutdown() {
        Log.d(TAG, "Shutting down VideoInputController")
        stopStreaming()
        serviceScope.cancel()
    }
}
