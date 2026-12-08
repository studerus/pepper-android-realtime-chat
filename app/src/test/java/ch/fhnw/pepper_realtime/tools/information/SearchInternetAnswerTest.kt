package ch.fhnw.pepper_realtime.tools.information

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SearchInternetAnswerTest {

    @Test
    fun `request payload enables google search grounding with minimal thinking`() {
        val tool = SearchInternetTool()
        val payload = tool.buildRequestPayload("Who is the Swiss president?")

        val tools = payload.getJSONArray("tools")
        assertEquals(1, tools.length())
        assertTrue(tools.getJSONObject(0).has("google_search"))

        val thinking = payload.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertEquals("MINIMAL", thinking.getString("thinkingLevel"))

        val userText = payload.getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertEquals("Who is the Swiss president?", userText)
    }

    @Test
    fun `search answer extracts non-thought candidate text and handles empty responses`() {
        val tool = SearchInternetTool()

        val withThoughts = JSONObject(
            """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {"text": "internal reasoning", "thought": true},
                      {"text": null},
                      {"text": "   "},
                      {"text": "Guy Parmelin is Federal President in 2026."},
                      {"text": "Ignazio Cassis is Vice President."}
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        )
        assertEquals(
            "Guy Parmelin is Federal President in 2026. Ignazio Cassis is Vice President.",
            tool.searchAnswer(withThoughts)
        )

        assertTrue(tool.searchAnswer(JSONObject("""{"candidates":[]}""")).contains("couldn't find"))
        assertTrue(
            tool.searchAnswer(
                JSONObject("""{"candidates":[{"content":{"parts":[{"text":"only thought","thought":true}]}}]}""")
            ).contains("couldn't find")
        )
    }
}
