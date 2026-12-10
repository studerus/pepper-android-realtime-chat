package ch.fhnw.pepper_realtime.manager

import org.junit.Assert.*
import org.junit.Test

class ConversationLanguageTest {
    @Test fun `English is the default for missing and invalid preferences`() {
        for (code in listOf(null, "", "invalid")) {
            assertEquals(ConversationLanguage.ENGLISH, ConversationLanguage.fromCode(code))
        }
        assertEquals(16, ConversationLanguage.entries.size)
        assertEquals(16, ConversationLanguage.entries.map { it.code }.toSet().size)
    }

    @Test fun `all preferences preserve the custom prompt and append the policy once`() {
        val base = "Custom role\nKeep this text unchanged."
        for (language in ConversationLanguage.entries) {
            val result = ConversationLanguage.composePrompt(base, language.code)
            assertTrue(result.startsWith("$base\n\n# Conversation Language Setting"))
            assertEquals(1, Regex("# Conversation Language Setting").findAll(result).count())
            assertTrue(result.contains("These language rules override earlier language instructions."))
            assertTrue(result.contains("clarification"))
            assertTrue(result.contains("tool results"))
            assertTrue(result.contains("your own previous replies"))
            assertTrue(ConversationLanguage.composePrompt("", language.code).length < 650)
        }
    }

    @Test fun `no preference does not impose English and Swiss German is distinct`() {
        val none = ConversationLanguage.composePrompt("", "none")
        assertTrue(none.contains("Follow the language of the user's clearly understood speech"))
        assertFalse(none.contains("Default to "))
        assertFalse(none.contains("English"))
        assertTrue(ConversationLanguage.composePrompt("", "gsw").contains("not Standard German"))
        assertTrue(ConversationLanguage.composePrompt("", "de").contains("Default to German"))
    }

    @Test fun `every selected language defaults to preferred language and switches only on clear speech or explicit request`() {
        for (language in ConversationLanguage.entries.filter { it != ConversationLanguage.NONE }) {
            val prompt = ConversationLanguage.composePrompt("", language.code)
            assertTrue(prompt.contains("including greetings and clarification questions"))
            assertTrue(prompt.contains("Switch to another language only if the user clearly and unambiguously speaks to you in that language or explicitly asks to switch"))
            assertTrue(prompt.contains("Never switch language due to unclear or noisy speech"))
            assertFalse(prompt.contains("Follow the language of the user's clearly understood speech"))
        }
    }

    @Test fun `transcription hints are independent from output dialect and optional`() {
        assertNull(ConversationLanguage.NONE.transcriptionHint)
        assertEquals("de-CH", ConversationLanguage.SWISS_GERMAN.transcriptionHint)
        assertEquals("de", ConversationLanguage.GERMAN.transcriptionHint)
        assertEquals("en", ConversationLanguage.ENGLISH.transcriptionHint)
        assertEquals("es", ConversationLanguage.SPANISH.transcriptionHint)
    }

    @Test fun `local context is appended as a dedicated section when non-blank`() {
        val withContext = ConversationLanguage.composePrompt(
            basePrompt = "Base role",
            code = "de",
            localContext = "Located in Robo Lab, Basel."
        )
        assertTrue(withContext.contains("Base role\n\n# Local Context\nLocated in Robo Lab, Basel.\n\n# Conversation Language Setting"))

        val blankContext = ConversationLanguage.composePrompt("Base role", "de", "   ")
        assertFalse(blankContext.contains("# Local Context"))
    }
}
