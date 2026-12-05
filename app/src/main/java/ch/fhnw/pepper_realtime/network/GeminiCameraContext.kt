package ch.fhnw.pepper_realtime.network

import org.json.JSONArray
import org.json.JSONObject

/** The two Gemini 4 preambles for the same session. Never mutate the user's tool selection. */
internal class GeminiCameraContext private constructor(
    private val prompt: String,
    private val normalTools: JSONArray,
    private val streamingTools: JSONArray,
    private val canMoveHead: Boolean
) {
    fun instruction(streaming: Boolean): JSONObject {
        val text = if (streaming) {
            val direction = if (canMoveHead) " Only use look_at_position for a requested change of viewpoint and describe the frame returned by that tool." else " If another angle is needed, ask the user to aim the camera."
            "$prompt\n\nThe live camera is on. Answer questions about the current view directly from the incoming video frames, without announcing or taking a photo.$direction"
        } else prompt
        return JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
    }

    fun tools(streaming: Boolean) = if (streaming) streamingTools else normalTools

    fun update(streaming: Boolean): JSONObject = JSONObject().put("contextUpdate", JSONObject()
        .put("systemInstruction", instruction(streaming))
        .put("tools", JSONObject().put("tools", tools(streaming))))

    companion object {
        fun create(prompt: String, normalTools: JSONArray, isPepper: Boolean): GeminiCameraContext {
            val tools = JSONArray(normalTools.toString())
            var canMoveHead = false
            for (i in tools.length() - 1 downTo 0) {
                val declarations = tools.getJSONObject(i).optJSONArray("functionDeclarations") ?: continue
                for (j in declarations.length() - 1 downTo 0) {
                    val decl = declarations.getJSONObject(j)
                    when (decl.optString("name")) {
                        "analyze_vision" -> declarations.remove(j)
                        "look_at_position" -> if (isPepper) {
                            canMoveHead = true
                            decl.put("description", "Change Pepper's gaze only for a requested change of viewpoint. Coordinates in metres relative to the base: x forward, y left, z up. Returns a live camera frame from the new view. Do not call for questions about the current view.")
                        } else declarations.remove(j) // The phone's simulated LookAt cannot aim its camera.
                    }
                }
                if (declarations.length() == 0) tools.remove(i)
            }
            return GeminiCameraContext(prompt, normalTools, tools, canMoveHead)
        }
    }
}
