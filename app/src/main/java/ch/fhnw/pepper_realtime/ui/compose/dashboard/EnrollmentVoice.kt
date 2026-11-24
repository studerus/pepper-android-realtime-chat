package ch.fhnw.pepper_realtime.ui.compose.dashboard

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

// Directions refer to the participant's own left/right, not the robot's.
internal fun poseCue(pose: String): String = when (pose) {
    "front" -> "Look straight at me and hold still."
    "left" -> "Turn your head slightly to your left. Keep your shoulders still."
    "right" -> "Turn your head slightly to your right. Keep your shoulders still."
    "any" -> "Hold your head still at the angle you want."
    else -> error("Unknown enrollment pose: $pose")
}

internal class EnrollmentVoice(private val context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val tts = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }

    suspend fun say(text: String) {
        if (speakOnRobot(context, text)) return
        if (withTimeoutOrNull(2000) { ready.await() } != true) return
        if (tts.setLanguage(Locale.ENGLISH) < TextToSpeech.LANG_AVAILABLE) return
        val id = UUID.randomUUID().toString()
        val finished = CompletableDeferred<Unit>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == id) finished.complete(Unit) }
            @Deprecated("Android TTS callback")
            override fun onError(utteranceId: String?) { onDone(utteranceId) }
        })
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS &&
            withTimeoutOrNull(8000) { finished.await() } == null) tts.stop()
    }

    fun close() { tts.stop(); tts.shutdown() }
}
