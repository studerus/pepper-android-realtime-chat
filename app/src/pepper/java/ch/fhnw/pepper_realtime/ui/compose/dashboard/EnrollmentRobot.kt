package ch.fhnw.pepper_realtime.ui.compose.dashboard

import android.content.Context
import android.content.ContextWrapper
import ch.fhnw.pepper_realtime.ui.ChatActivity
import com.aldebaran.qi.Future
import com.aldebaran.qi.sdk.QiContext
import com.aldebaran.qi.sdk.builder.LookAtBuilder
import com.aldebaran.qi.sdk.builder.SayBuilder
import com.aldebaran.qi.sdk.`object`.actuation.LookAtMovementPolicy
import com.aldebaran.qi.sdk.`object`.conversation.BodyLanguageOption
import com.aldebaran.qi.sdk.`object`.locale.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot

private tailrec fun Context.robot(): QiContext? = when (this) {
    is ChatActivity -> toolContext?.qiContext as? QiContext
    is ContextWrapper -> baseContext.robot()
    else -> null
}

private suspend fun <T> Future<T>.awaitOwned(): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { requestCancellation() }
    thenConsume { if (cont.isActive) {
        try { cont.resume(it.get()) } catch (e: Exception) { cont.resumeWithException(e) }
    } }
}

internal suspend fun speakOnRobot(context: Context, text: String): Boolean {
    val qi = context.robot() ?: return false
    return withTimeoutOrNull(10000) {
        try {
            val say = SayBuilder.with(qi).withText(text).withLocale(Locale(Language.ENGLISH, Region.UNITED_STATES))
                .withBodyLanguageOption(BodyLanguageOption.DISABLED).buildAsync().awaitOwned()
            say.async().run().awaitOwned()
            true
        } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    } ?: false
}

internal suspend fun orientForEnrollment(context: Context) {
    val qi = context.robot() ?: return
    withContext(Dispatchers.IO) {
        withTimeoutOrNull(2200) {
            try {
                val target = qi.humanAwareness.humansAround.singleOrNull()?.headFrame ?: return@withTimeoutOrNull
                val look = LookAtBuilder.with(qi).withFrame(target).buildAsync().awaitOwned()
                look.policy = LookAtMovementPolicy.HEAD_ONLY
                val gazeFrame = qi.actuation.gazeFrame()
                val run = look.async().run()
                try {
                    while (!run.isDone) {
                        val v = target.async().computeTransform(gazeFrame).awaitOwned().transform.translation
                        if (v.x > 0 && hypot(v.y, v.z) < v.x * .12) break
                        delay(100)
                    }
                } finally { run.requestCancellation() }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                // Face placement and stability are still checked by the camera.
            }
        }
    }
}
