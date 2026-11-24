package ch.fhnw.pepper_realtime.ui.compose.dashboard

import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ch.fhnw.pepper_realtime.service.LocalFaceRecognitionService
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.UUID

private fun feedback(code: String): String = when (code) {
    "no_face", "center" -> "Stand in front of my camera."
    "multiple_faces" -> "Please step into view one person at a time."
    "too_far" -> "Come a little closer."
    "blur", "hold_still" -> "Hold still for a moment in good light."
    "pose" -> "Try the indicated head direction again."
    "head" -> "My head could not settle. Please try again."
    "expired" -> "Registration expired. Close and start again."
    "busy" -> "Another registration is active."
    "update" -> "Update the head server and camera daemon first."
    "camera" -> "No fresh camera frames with head position. Check the camera daemon."
    "name" -> "Please enter a different name."
    else -> "Could not complete the request. Check the connection to Pepper."
}

@Composable
internal fun FaceEnrollmentDialog(name: String, single: Boolean,
    service: LocalFaceRecognitionService, quietMic: () -> (() -> Unit),
    onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val id = remember { UUID.randomUUID().toString().replace("-", "") }
    val poses = remember { if (single) listOf("any") else listOf("front", "left", "right") }
    val previews = remember { mutableStateMapOf<String, ByteArray>() }
    val actions = remember { Channel<String>(Channel.RENDEZVOUS) }
    var cue by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val dismiss by rememberUpdatedState(onDismiss)
    val saved by rememberUpdatedState(onSaved)
    DisposableEffect(id) {
        val restore = quietMic()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) dismiss()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); restore() }
    }

    LaunchedEffect(id) {
        val voice = EnrollmentVoice(context)
        var committed = false
        try {
            service.enrollmentRequest("start", id, "name" to name, "mode" to if (single) "single" else "guided")
            orientForEnrollment(context)
            while (true) {
                val pose = poses[index]
                cue = poseCue(pose)
                error = ""
                voice.say(cue)
                try {
                    val response = service.enrollmentRequest("capture", id, "pose" to pose)
                    previews[pose] = Base64.decode(response.getString("preview"), Base64.DEFAULT)
                } catch (e: LocalFaceRecognitionService.EnrollmentFailure) {
                    if (e.reason == "expired") throw e
                    error = feedback(e.reason)
                    voice.say(error)
                    retry = true
                    actions.receive()
                    retry = false
                    continue
                }
                val missing = poses.indexOfFirst { it !in previews }
                if (missing >= 0) { index = missing; continue }
                reviewing = true
                val choice = actions.receive()
                reviewing = false
                if (choice == "save") {
                    saving = true
                    service.enrollmentRequest("save", id)
                    committed = true
                    saved()
                    break
                }
                index = poses.indexOf(choice)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = feedback((e as? LocalFaceRecognitionService.EnrollmentFailure)?.reason ?: "network")
        } finally {
            voice.close()
            saving = false
            if (!committed) withContext(NonCancellable) {
                withTimeoutOrNull(8000) { try { service.enrollmentRequest("cancel", id) } catch (_: Exception) {} }
            }
        }
    }

    AlertDialog(onDismissRequest = { if (!saving) dismiss() },
        title = { Text("$name: ${if (reviewing) "Review" else "${index + 1}/${poses.size}"}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reviewing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        poses.forEach { pose ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                AsyncImage(previews[pose], poseCue(pose), Modifier.fillMaxWidth().height(80.dp))
                                Text(pose.replaceFirstChar { it.uppercaseChar() })
                                TextButton(onClick = { actions.trySend(pose) }) {
                                    Text("Retake")
                                }
                            }
                        }
                    }
                } else {
                    Text(cue)
                    if (error.isNotEmpty()) Text(error)
                    else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (reviewing || retry) Button(onClick = { actions.trySend(if (reviewing) "save" else "retry") }) {
                Text(if (reviewing) "Save" else "Retry")
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") } })
}
