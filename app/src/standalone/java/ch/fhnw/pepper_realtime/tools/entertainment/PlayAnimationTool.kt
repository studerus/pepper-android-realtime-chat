package ch.fhnw.pepper_realtime.tools.entertainment

import android.util.Log
import ch.fhnw.pepper_realtime.tools.Tool
import ch.fhnw.pepper_realtime.tools.ToolContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stub implementation of PlayAnimationTool for standalone mode.
 */
class PlayAnimationTool : Tool {

    companion object {
        private const val TAG = "PlayAnimationTool[STUB]"
    }

    override fun getName(): String = "play_animation"

    // Don't request another response if the model already announced the animation
    override val skipResponseIfAnnounced: Boolean = true

    override fun getDefinition(): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("name", getName())
            put("description", "Play an animation on Pepper robot. Call immediately without announcing it first — this tool returns as soon as the animation starts, so you can speak naturally while it plays. Never speak or write stage directions like *bows* or *waves*.")
            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("animation_name", JSONObject()
                        .put("type", "string")
                        .put("description", "Name of animation to play")
                        .put("enum", JSONArray()
                            .put("wave")
                            .put("bow")
                            .put("shrug")
                            .put("think")
                            .put("celebrate")))
                })
                put("required", JSONArray().put("animation_name"))
            })
        }
    }

    override fun execute(args: JSONObject, context: ToolContext): String {
        val animationName = args.optString("animation_name", "")
        Log.i(TAG, "🤖 [SIMULATED] Play animation: $animationName")
        return JSONObject()
            .put("success", true)
            .put("message", "Would play animation: $animationName")
            .toString()
    }

}


