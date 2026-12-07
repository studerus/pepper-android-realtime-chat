package ch.fhnw.pepper_realtime.controller

internal object PepperStreamFrame {
    const val MAX_DIMENSION = 512
    private const val FRAME_INTERVAL_MS = 1000L

    fun delayAfter(elapsedMs: Long): Long = (FRAME_INTERVAL_MS - elapsedMs).coerceAtLeast(0)

    // The final resize fits the longest side, so the short side need not be 512 px.
    fun sampleSize(width: Int, height: Int): Int =
        Integer.highestOneBit((maxOf(width, height) / MAX_DIMENSION).coerceAtLeast(1))
}
