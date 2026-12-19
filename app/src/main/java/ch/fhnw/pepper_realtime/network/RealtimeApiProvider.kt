package ch.fhnw.pepper_realtime.network

import android.util.Log

const val XAI_THINK_FAST_2_MODEL = "grok-voice-think-fast-2.0"
const val XAI_THINK_FAST_1_MODEL = "grok-voice-think-fast-1.0"
const val XAI_VOICE_3_MODEL = "grok-voice-3.0"
const val XAI_DEFAULT_MODEL = XAI_VOICE_3_MODEL
const val XAI_FAST_MODEL = "grok-voice-fast-1.0"
const val XAI_LEGACY_MODEL_LABEL = "Grok Voice Agent"
const val GEMINI_38_LIVE_MODEL = "models/gemini-3.8-live"
const val GEMINI_4_LIVE_MODEL = "models/gemini-4-live"
const val GEMINI_LIVE_1_MODEL = "models/gemini-live-1"

/**
 * Enumeration of available Realtime API providers
 * Supports Azure OpenAI, direct OpenAI, and x.ai connections
 */
enum class RealtimeApiProvider(
    private val displayName: String,
    private val modelName: String
) {
    AZURE_OPENAI("Azure OpenAI", "gpt-4o-realtime-preview"),
    OPENAI_DIRECT("OpenAI Direct", "gpt-realtime-2.1"),
    XAI("x.ai Grok", XAI_DEFAULT_MODEL),
    // Google Live API requires models/ prefix for BidiGenerateContent
    GOOGLE_GEMINI("Google Gemini", GEMINI_4_LIVE_MODEL);

    fun getDisplayName(): String = displayName

    /**
     * Get WebSocket URL for this provider
     *
     * @param azureEndpoint Azure endpoint (only used for Azure provider)
     * @param model         Specific model to use (overrides default modelName)
     * @param googleApiKey  Google API key (only used for Google provider, passed as URL param)
     * @return WebSocket URL
     */
    fun getWebSocketUrl(azureEndpoint: String?, model: String?, googleApiKey: String? = null): String {
        val requestedModel = if (!model.isNullOrBlank()) model.trim() else modelName
        val actualModel = if (this == XAI && requestedModel == XAI_LEGACY_MODEL_LABEL) {
            XAI_DEFAULT_MODEL
        } else {
            requestedModel
        }
        return when (this) {
            AZURE_OPENAI -> {
                val endpoint = azureEndpoint.orEmpty().trim().trimEnd('/')
                val uri = java.net.URI(if ("://" in endpoint) endpoint else "wss://$endpoint")
                require((uri.scheme.equals("https", true) || uri.scheme.equals("wss", true)) &&
                    uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null &&
                    uri.rawFragment == null && uri.rawPath.isNullOrEmpty()) { "Expected an Azure resource hostname or secure base URL" }
                if (isOpenAiGaRealtimeModel(actualModel)) {
                    "wss://${uri.rawAuthority}/openai/v1/realtime?model=$actualModel"
                } else {
                    "wss://${uri.rawAuthority}/openai/realtime?api-version=2025-04-01-preview&deployment=$actualModel"
                }
            }
            OPENAI_DIRECT -> "wss://api.openai.com/v1/realtime?model=$actualModel"
            XAI -> "wss://api.x.ai/v1/realtime?model=$actualModel"
            GOOGLE_GEMINI -> {
                val version = if (usesGeminiBetaLiveApi(actualModel)) "v1beta" else "v1alpha"
                "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$version.GenerativeService.BidiGenerateContent?key=${googleApiKey ?: ""}"
            }
        }
    }

    /**
     * Check if this provider requires Azure configuration
     *
     * @return true if Azure keys are needed
     */
    fun isAzureProvider(): Boolean = this == AZURE_OPENAI

    /**
     * Check if this is the Google Gemini provider
     */
    fun isGoogleProvider(): Boolean = this == GOOGLE_GEMINI

    /**
     * Check if this provider requires an Authorization header
     * Google uses API key in URL instead
     */
    fun requiresAuthHeader(): Boolean = this != GOOGLE_GEMINI

    /**
     * Get authentication header name for this provider
     * Azure uses "api-key", OpenAI and x.ai use "Authorization"
     * Google doesn't use auth headers (API key is in URL)
     */
    fun getAuthHeaderName(): String = when (this) {
        AZURE_OPENAI -> "api-key"
        OPENAI_DIRECT, XAI -> "Authorization"
        GOOGLE_GEMINI -> "" // No header needed - API key is in URL
    }

    /**
     * Get authentication header value for this provider
     *
     * @param azureKey  Azure OpenAI key (for Azure provider)
     * @param openaiKey Direct OpenAI key (for OpenAI provider)
     * @param xaiKey    x.ai API key (for XAI provider)
     * @return Authorization header value
     */
    fun getAuthorizationHeader(azureKey: String?, openaiKey: String?, xaiKey: String? = null): String {
        return when (this) {
            AZURE_OPENAI -> azureKey ?: ""
            OPENAI_DIRECT -> "Bearer ${openaiKey ?: ""}"
            XAI -> "Bearer ${xaiKey ?: ""}"
            GOOGLE_GEMINI -> "" // No header needed - API key is in URL
        }
    }

    /**
     * Return display name for UI presentation (e.g., in spinners)
     */
    override fun toString(): String = displayName

    companion object {
        private const val TAG = "RealtimeApiProvider"
        private val OPENAI_GA_REALTIME_PREFIX = "gpt-realtime"

        /**
         * Parse provider from string (for settings persistence)
         *
         * @param value String representation
         * @return Provider enum or default (AZURE_OPENAI)
         */
        fun fromString(value: String?): RealtimeApiProvider {
            if (value == null) return AZURE_OPENAI

            return try {
                valueOf(value)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Unknown provider: $value, using default")
                AZURE_OPENAI
            }
        }

        /**
         * Returns true for OpenAI Realtime GA models that use the newer session schema.
         * Examples: gpt-realtime, gpt-realtime-mini, gpt-realtime-1.5, gpt-realtime-2,
         * gpt-realtime-2.1, gpt-realtime-2.1-mini, and their snapshots.
         */
        fun isOpenAiGaRealtimeModel(model: String?): Boolean {
            if (model.isNullOrBlank()) return false
            val normalized = model.trim().lowercase()
            return normalized.startsWith(OPENAI_GA_REALTIME_PREFIX) && !normalized.contains("preview")
        }

        /**
         * Returns true for Gemini 3.1 models which use different API semantics
         * (thinkingLevel instead of thinkingBudget, realtimeInput for text, no proactive audio, etc.)
         */
        fun isGemini31Model(model: String?): Boolean {
            if (model.isNullOrBlank()) return false
            val normalized = model.trim().lowercase()
            return normalized.removePrefix("models/").startsWith("gemini-3.1-")
        }

        fun isGemini38LiveModel(model: String?): Boolean =
            model?.trim()?.lowercase()?.removePrefix("models/") == "gemini-3.8-live"

        fun isGemini4LiveModel(model: String?): Boolean =
            model?.trim()?.removePrefix("models/") == GEMINI_4_LIVE_MODEL.removePrefix("models/")

        fun isGeminiLive1Model(model: String?): Boolean =
            model?.trim()?.removePrefix("models/") == GEMINI_LIVE_1_MODEL.removePrefix("models/")

        // Duplex 1 uses Live Interactions, not the BidiGenerateContent protocol.
        fun usesGeminiBetaLiveApi(model: String?): Boolean =
            isGemini4LiveModel(model) || isGeminiLive1Model(model)

        fun supportsGoogleImageToolResponse(model: String?): Boolean =
            isGemini31Model(model) || isGemini38LiveModel(model) || usesGeminiBetaLiveApi(model)

        fun supportsGoogleSessionResumption(model: String?): Boolean =
            isGemini31Model(model) || usesGeminiBetaLiveApi(model)

        fun supportsGoogleContextUpdate(model: String?): Boolean =
            usesGeminiBetaLiveApi(model)

        /**
         * Returns true for OpenAI Realtime models that support configurable reasoning effort
         * (GPT-5-class gpt-realtime-2 / gpt-realtime-2.1 families with reasoning levels:
         * minimal, low, medium, high, xhigh).
         *
         * Older GA models (gpt-realtime, gpt-realtime-mini, gpt-realtime-1.5) do not expose
         * a reasoning effort knob and must not receive this field.
         */
        fun isOpenAiReasoningModel(model: String?): Boolean {
            if (model.isNullOrBlank()) return false
            val normalized = model.trim().lowercase()
            return OPENAI_REASONING_MODEL_FAMILIES.any { matchesOpenAiModelFamily(normalized, it) }
        }

        private val OPENAI_REASONING_MODEL_FAMILIES = listOf(
            "gpt-realtime-2.1-mini",
            "gpt-realtime-2.1",
            "gpt-realtime-2",
        )

        private fun matchesOpenAiModelFamily(normalized: String, familyPrefix: String): Boolean {
            return normalized == familyPrefix || normalized.startsWith("$familyPrefix-")
        }
    }
}
