package ch.fhnw.pepper_realtime.service

import java.io.Closeable
import java.util.concurrent.atomic.AtomicReference

/** Camera2 can disconnect the streaming client if a concurrent still capture opens its camera. */
internal object StandaloneCameraAccess {
    private val owner = AtomicReference<Any?>()

    fun tryAcquire(): Closeable? {
        val token = Any()
        return if (owner.compareAndSet(null, token)) Closeable { owner.compareAndSet(token, null) } else null
    }
}
