package ch.fhnw.pepper_realtime.manager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryGameManagerTest {

    @Test
    fun `all memory symbols are unique and supported on Pepper Android 6_0`() {
        val manager = MemoryGameManager()
        val symbols = manager.allSymbols.toList()
        assertEquals("Symbols must be unique", symbols.size, symbols.toSet().size)
        assertTrue("Need at least 12 pairs for hard mode", symbols.size >= 12)

        for (symbol in symbols) {
            val cp = symbol.codePointAt(0)
            // Pepper runs Android 6.0.0 (API 23), whose NotoColorEmoji predates Unicode 8.0/9.0 additions.
            assertFalse("Symbol $symbol (U+${cp.toString(16)}) is Unicode 8.0+ Supplemental Symbols", cp >= 0x1F900)
            assertFalse("Symbol $symbol (U+${cp.toString(16)}) is Unicode 8.0 food emoji", cp == 0x1F32D || cp == 0x1F37F)
        }
    }
}
