package ch.fhnw.pepper_realtime.controller

import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal class HeadVideoFrame(val jpeg: ByteArray, val frameAgeMs: Long?, val cacheAgeMs: Long?)

/** One reader per stream; no frame is downloaded unless the user has started streaming. */
internal class HeadVideoClient(
    private val client: OkHttpClient = http,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    companion object {
        private val http = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(800, TimeUnit.MILLISECONDS)
            .build()
        private val request = Request.Builder().url("http://198.18.0.1:5000/camera/live.jpg").build()
    }

    private var retryAt = 0L
    private var lastFrameId: Long? = null

    fun backOff() { retryAt = clock() + 30_000 }

    fun next(directed: Boolean): HeadVideoFrame? {
        // A cached image cannot prove it was captured after a gaze movement.
        if (directed || clock() < retryAt) return null
        val frame = try {
            client.newCall(request).execute().use { response ->
                val body = response.body ?: return@use null
                val id = response.header("X-Frame-Id")?.toLongOrNull()
                val length = body.contentLength()
                if (response.code != 200 || body.contentType()?.toString() != "image/jpeg" ||
                    id == null || id <= 0 || id == lastFrameId || length !in 1L..524288L) return@use null
                fun age(header: String) = response.header(header)?.toLongOrNull()?.takeIf { it in 0L..60000L }
                HeadVideoFrame(body.source().readByteArray(length), age("X-Frame-Age-Ms"),
                    age("X-Cache-Age-Ms")).also { lastFrameId = id }
            }
        } catch (_: IOException) {
            null
        }
        if (frame == null) backOff()
        return frame
    }
}
