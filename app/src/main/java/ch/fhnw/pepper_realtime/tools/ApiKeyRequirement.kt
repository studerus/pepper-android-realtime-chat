package ch.fhnw.pepper_realtime.tools

/**
 * Represents whether a tool requires an API key to function.
 * Uses sealed class for type-safe handling of API key requirements.
 */
sealed class ApiKeyRequirement {
    /**
     * Tool does not require any API key
     */
    data object None : ApiKeyRequirement()

    /**
     * Tool requires an API key of a specific type
     */
    data class Required(val type: ApiKeyType) : ApiKeyRequirement()
}

/**
 * Types of API keys that tools can require
 */
enum class ApiKeyType {
    GOOGLE,
    GOOGLE_MAPS,
    OPENWEATHER,
    YOUTUBE,
    GROQ;

    fun isAvailable(context: ToolContext): Boolean {
        return when (this) {
            GOOGLE -> context.apiKeyManager.isInternetSearchAvailable()
            GOOGLE_MAPS -> context.apiKeyManager.isDirectionsAvailable()
            OPENWEATHER -> context.apiKeyManager.isWeatherAvailable()
            YOUTUBE -> context.apiKeyManager.isYouTubeAvailable()
            GROQ -> context.apiKeyManager.isVisionAnalysisAvailable()
        }
    }


}

