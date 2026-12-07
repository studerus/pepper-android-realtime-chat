package ch.fhnw.pepper_realtime.controller

import org.junit.Assert.assertEquals
import org.junit.Test

class PepperStreamFrameTest {
    @Test fun cadenceAccountsForWorkWithoutAccumulatingMissedFrames() {
        assertEquals(600L, PepperStreamFrame.delayAfter(400))
        assertEquals(0L, PepperStreamFrame.delayAfter(1000))
        assertEquals(0L, PepperStreamFrame.delayAfter(2350))
    }

    @Test fun decodeUsesPowerOfTwoWithoutUndershootingTarget() {
        assertEquals(2, PepperStreamFrame.sampleSize(1280, 960))
        assertEquals(2, PepperStreamFrame.sampleSize(960, 1280))
        assertEquals(1, PepperStreamFrame.sampleSize(1023, 800))
        assertEquals(2, PepperStreamFrame.sampleSize(1024, 768))
        assertEquals(4, PepperStreamFrame.sampleSize(2560, 1440))
        assertEquals(1, PepperStreamFrame.sampleSize(320, 240))
    }
}
