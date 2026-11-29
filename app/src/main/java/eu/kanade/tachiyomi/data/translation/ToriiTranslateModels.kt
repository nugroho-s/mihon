package eu.kanade.tachiyomi.data.translation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class ToriiTranslationOptions(
    val targetLang: String = DEFAULT_TARGET_LANG,
    val translator: String = DEFAULT_MODEL,
    val font: String = DEFAULT_FONT,
    val textAlign: String = DEFAULT_TEXT_ALIGN,
) {
    companion object {
        const val DEFAULT_TARGET_LANG = "en"
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite"
        const val DEFAULT_FONT = "wildwords"
        const val DEFAULT_TEXT_ALIGN = "auto"

        val LANGUAGES: List<Pair<String, String>> = listOf(
            "en" to "English",
            "es" to "Spanish",
            "pt-br" to "Portuguese (Brazil)",
            "fr" to "French",
            "de" to "German",
            "id" to "Indonesian",
            "vi" to "Vietnamese",
            "ru" to "Russian",
            "ar" to "Arabic",
            "zh-cn" to "Chinese (Simplified)",
            "zh-tw" to "Chinese (Traditional)",
            "ja" to "Japanese",
            "ko" to "Korean",
            "th" to "Thai",
            "it" to "Italian",
            "pl" to "Polish",
            "tr" to "Turkish",
        )

        val MODELS: List<Pair<String, String>> = listOf(
            "gemini-3.1-flash-lite" to "Gemini 3.1 Flash Lite",
            "gpt-6-luna" to "GPT-6 Luna",
            "claude-haiku-5.5" to "Claude Haiku 5.5",
            "deepseek-v4.1-flash" to "DeepSeek V4.1 Flash",
        )

        val FONTS: List<Pair<String, String>> = listOf(
            "wildwords" to "WildWords",
            "noto" to "Noto Sans",
            "badcomic" to "Bad Comic",
            "komika" to "Komika Jam",
            "mashanzheng" to "Ma Shan Zheng",
        )

        val TEXT_ALIGNS: List<Pair<String, String>> = listOf(
            "auto" to "Auto",
            "left" to "Left",
            "center" to "Center",
            "right" to "Right",
        )
    }
}

data class ToriiTranslationResult(
    val imageBytes: ByteArray,
    val creditsUsed: Double?,
    val creditsRemaining: Double?,
    val stackSurcharge: Double? = null,
    val context: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ToriiTranslationResult) return false
        return imageBytes.contentEquals(other.imageBytes) &&
            creditsUsed == other.creditsUsed &&
            creditsRemaining == other.creditsRemaining &&
            stackSurcharge == other.stackSurcharge &&
            context == other.context
    }

    override fun hashCode(): Int {
        var result = imageBytes.contentHashCode()
        result = 31 * result + (creditsUsed?.hashCode() ?: 0)
        result = 31 * result + (creditsRemaining?.hashCode() ?: 0)
        result = 31 * result + (stackSurcharge?.hashCode() ?: 0)
        result = 31 * result + (context?.hashCode() ?: 0)
        return result
    }
}

class ToriiTranslateException(
    val statusCode: Int? = null,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /**
     * Auth or billing errors should abort remaining pages in a chapter batch immediately.
     */
    val isFatalForBatch: Boolean
        get() = statusCode == 401 || statusCode == 402 || statusCode == 403
}

@Serializable
internal data class ToriiUploadResponse(
    val image: String? = null,
    val context: String? = null,
    val credits: Double? = null,
    @SerialName("credits_used") val creditsUsed: Double? = null,
    @SerialName("credits_remaining") val creditsRemaining: Double? = null,
    val metadata: ToriiUploadMetadata? = null,
    val error: String? = null,
    val message: String? = null,
)

@Serializable
internal data class ToriiUploadMetadata(
    @SerialName("credits_used") val creditsUsed: Double? = null,
    @SerialName("stack_surcharge") val stackSurcharge: Double? = null,
    @SerialName("fallback_model") val fallbackModel: String? = null,
)

@Serializable
internal data class ToriiCreditsResponse(
    val credits: Double? = null,
    val error: String? = null,
    val message: String? = null,
)
