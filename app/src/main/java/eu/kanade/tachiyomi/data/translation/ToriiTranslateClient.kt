package eu.kanade.tachiyomi.data.translation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import kotlin.math.round
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Client for the Torii Image Translator API (https://toriitranslate.com/api).
 */
@Inject
@SingleIn(AppScope::class)
class ToriiTranslateClient(
    private val networkHelper: NetworkHelper,
    private val json: Json,
) {

    // Translation requests can take tens of seconds and must never serve stale HTTP cache entries.
    private val httpClient: OkHttpClient by lazy {
        networkHelper.client.newBuilder()
            .cache(null)
            .connectTimeout(30.seconds)
            .readTimeout(120.seconds)
            .writeTimeout(60.seconds)
            .callTimeout(3.minutes)
            .build()
    }

    /**
     * Fetches the current credit balance for [apiKey], or null if unavailable.
     */
    suspend fun fetchCredits(apiKey: String): Double? = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) return@withContext null

        val request = Request.Builder()
            .url(CREDITS_URL)
            .header("Authorization", "Bearer $trimmedKey")
            .get()
            .build()

        try {
            httpClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) return@withContext null
                if (response.header("success")?.equals("false", ignoreCase = true) == true) {
                    return@withContext null
                }
                val headerCredits = response.header("credits")?.toDoubleOrNull()
                val body = response.body.string()
                if (body.isBlank()) return@withContext headerCredits
                val parsed = runCatching { json.decodeFromString<ToriiCreditsResponse>(body) }.getOrNull()
                parsed?.credits ?: headerCredits
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Translates a single image via `POST /api/v2/upload`.
     *
     * If [knownCreditsBefore] is provided, it is used to derive credits spent whenever the API
     * response only reports remaining balance instead of an explicit `credits_used` field.
     */
    suspend fun translateImage(
        apiKey: String,
        imageBytes: ByteArray,
        options: ToriiTranslationOptions,
        context: String? = null,
        knownCreditsBefore: Double? = null,
    ): ToriiTranslationResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            throw ToriiTranslateException(message = "Torii Translate API key is required.")
        }

        val creditsBefore = knownCreditsBefore ?: fetchCredits(trimmedKey)

        val (filename, mediaType) = detectImageFormat(imageBytes)
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("target_lang", options.targetLang)
            .addFormDataPart("translator", options.translator)
            .addFormDataPart("font", options.font)
            .addFormDataPart("text_align", options.textAlign)
            .apply {
                if (!context.isNullOrBlank()) {
                    addFormDataPart("context", context)
                }
            }
            .addFormDataPart("file", filename, imageBytes.toRequestBody(mediaType))
            .build()

        val request = Request.Builder()
            .url(UPLOAD_URL)
            .header("Authorization", "Bearer $trimmedKey")
            .post(requestBody)
            .build()

        val parsed = httpClient.newCall(request).await().use { response ->
            parseUploadResponse(response, creditsBefore)
        }

        if (parsed.creditsUsed != null) {
            return@withContext parsed
        }

        val creditsAfter = parsed.creditsRemaining ?: fetchCredits(trimmedKey)
        val computedUsed = computeCreditsUsed(creditsBefore, creditsAfter)
        parsed.copy(
            creditsUsed = computedUsed,
            creditsRemaining = creditsAfter,
        )
    }

    internal fun parseUploadResponse(
        response: Response,
        creditsBefore: Double?,
    ): ToriiTranslationResult {
        val successHeader = response.header("success")
        val headerCredits = response.header("credits")?.toDoubleOrNull()
        val headerCreditsUsed = (response.header("credits-used") ?: response.header("x-credits-used"))
            ?.toDoubleOrNull()
        val contentType = (response.header("Content-Type") ?: response.body.contentType()?.toString())
            .orEmpty()
            .lowercase()

        if (!response.isSuccessful || successHeader?.equals("false", ignoreCase = true) == true) {
            val rawError = runCatching { response.body.string() }.getOrNull().orEmpty()
            val message = extractErrorMessage(rawError, response.code)
            throw ToriiTranslateException(statusCode = response.code, message = message)
        }

        if (contentType.startsWith("image/")) {
            val bytes = response.body.bytes()
            if (bytes.isEmpty()) {
                throw ToriiTranslateException(
                    statusCode = response.code,
                    message = "Empty image returned from Torii Translate.",
                )
            }
            val used = headerCreditsUsed ?: computeCreditsUsed(creditsBefore, headerCredits)
            return ToriiTranslationResult(
                imageBytes = bytes,
                creditsUsed = used,
                creditsRemaining = headerCredits,
            )
        }

        val rawBody = response.body.string()
        val payload = try {
            json.decodeFromString<ToriiUploadResponse>(rawBody)
        } catch (e: Exception) {
            throw ToriiTranslateException(
                statusCode = response.code,
                message = "Invalid response from Torii Translate.",
                cause = e,
            )
        }

        if (!payload.error.isNullOrBlank()) {
            throw ToriiTranslateException(statusCode = response.code, message = payload.error)
        }

        val encodedImage = payload.image
        if (encodedImage.isNullOrBlank()) {
            throw ToriiTranslateException(
                statusCode = response.code,
                message = payload.message ?: "No translated image returned by Torii Translate.",
            )
        }

        val decodedBytes = decodeImageData(encodedImage)
        val remaining = payload.creditsRemaining ?: payload.credits ?: headerCredits
        val used = payload.creditsUsed
            ?: payload.metadata?.creditsUsed
            ?: headerCreditsUsed
            ?: computeCreditsUsed(creditsBefore, remaining)

        return ToriiTranslationResult(
            imageBytes = decodedBytes,
            creditsUsed = used,
            creditsRemaining = remaining,
            stackSurcharge = payload.metadata?.stackSurcharge,
            context = payload.context,
        )
    }

    private fun extractErrorMessage(rawBody: String, statusCode: Int): String {
        if (rawBody.isNotBlank()) {
            val parsed = runCatching { json.decodeFromString<ToriiUploadResponse>(rawBody) }.getOrNull()
            val jsonMessage = parsed?.error ?: parsed?.message
            if (!jsonMessage.isNullOrBlank()) return jsonMessage
            return rawBody.trim().take(300)
        }
        return "Torii Translate request failed (HTTP $statusCode)."
    }

    companion object {
        const val BASE_URL = "https://api.toriitranslate.com"
        const val UPLOAD_URL = "$BASE_URL/api/v2/upload"
        const val CREDITS_URL = "$BASE_URL/api/credits"

        internal fun decodeImageData(data: String): ByteArray {
            val base64Part = if (data.startsWith("data:", ignoreCase = true)) {
                val commaIndex = data.indexOf(',')
                if (commaIndex == -1) {
                    throw ToriiTranslateException(message = "Malformed image data URL in Torii Translate response.")
                }
                data.substring(commaIndex + 1)
            } else {
                data
            }

            val decoded = base64Part.trim().decodeBase64()?.toByteArray()
            if (decoded == null || decoded.isEmpty()) {
                throw ToriiTranslateException(message = "Failed to decode translated image data.")
            }
            return decoded
        }

        internal fun computeCreditsUsed(before: Double?, after: Double?): Double? {
            if (before == null || after == null) return null
            val diff = before - after
            if (diff < 0.0) return null
            return round(diff * 1000.0) / 1000.0
        }

        internal fun detectImageFormat(bytes: ByteArray): Pair<String, MediaType> {
            return when {
                bytes.size >= 4 &&
                    bytes[0] == 0x89.toByte() &&
                    bytes[1] == 0x50.toByte() &&
                    bytes[2] == 0x4E.toByte() &&
                    bytes[3] == 0x47.toByte() -> "page.png" to "image/png".toMediaType()
                bytes.size >= 3 &&
                    bytes[0] == 0xFF.toByte() &&
                    bytes[1] == 0xD8.toByte() &&
                    bytes[2] == 0xFF.toByte() -> "page.jpg" to "image/jpeg".toMediaType()
                bytes.size >= 12 &&
                    bytes[0] == 0x52.toByte() &&
                    bytes[1] == 0x49.toByte() &&
                    bytes[2] == 0x46.toByte() &&
                    bytes[3] == 0x46.toByte() &&
                    bytes[8] == 0x57.toByte() &&
                    bytes[9] == 0x45.toByte() &&
                    bytes[10] == 0x42.toByte() &&
                    bytes[11] == 0x50.toByte() -> "page.webp" to "image/webp".toMediaType()
                bytes.size >= 4 &&
                    bytes[0] == 0x47.toByte() &&
                    bytes[1] == 0x49.toByte() &&
                    bytes[2] == 0x46.toByte() &&
                    bytes[3] == 0x38.toByte() -> "page.gif" to "image/gif".toMediaType()
                else -> "page.png" to "image/png".toMediaType()
            }
        }
    }
}
