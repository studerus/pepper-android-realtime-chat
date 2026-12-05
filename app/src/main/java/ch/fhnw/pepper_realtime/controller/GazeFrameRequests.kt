package ch.fhnw.pepper_realtime.controller

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Match a gaze request to a fresh stream capture, not a late result from before alignment. */
internal class GazeFrameRequests {
    private var active = false
    private val pending = mutableSetOf<CompletableDeferred<String?>>()

    @Synchronized fun setActive(active: Boolean) {
        this.active = active
        if (!active) {
            val stopped = pending.toList()
            pending.clear()
            stopped.forEach { it.complete(null) }
        }
    }

    suspend fun awaitNext(timeoutMs: Long): String? {
        val request = CompletableDeferred<String?>()
        synchronized(this) {
            if (!active) return null
            pending.add(request)
        }
        return try {
            withTimeoutOrNull(timeoutMs) { request.await() }
        } finally {
            synchronized(this) { pending.remove(request) }
        }
    }

    @Synchronized fun beginningCapture() = pending.toList()

    @Synchronized fun deliver(requests: List<CompletableDeferred<String?>>, jpeg: String): Boolean {
        var delivered = false
        for (request in requests) {
            if (pending.remove(request)) delivered = request.complete(jpeg) || delivered
        }
        return delivered
    }
}
