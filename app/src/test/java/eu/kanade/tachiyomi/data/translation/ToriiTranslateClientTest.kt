package eu.kanade.tachiyomi.data.translation

import android.content.Context
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.reader.formatCredits
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ToriiTranslateClientTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val pngBytes = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )

    private fun createClient(handler: (Request) -> Response): ToriiTranslateClient {
        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    handler(chain.request())
                },
            )
            .build()
        val networkHelper = mockk<NetworkHelper> {
            every { client } returns okHttpClient
        }
        return ToriiTranslateClient(networkHelper, json)
    }

    private fun jsonResponse(
        request: Request,
        code: Int = 200,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .apply {
                headers.forEach { (k, v) -> header(k, v) }
            }
            .build()
    }

    @Test
    fun `parses json upload response with metadata credits and context`() = runTest {
        val translatedBytes = byteArrayOf(1, 2, 3, 4, 5)
        val encoded = translatedBytes.toByteString().base64()
        var capturedAuth: String? = null
        var capturedMultipart: String? = null

        val client = createClient { request ->
            if (request.url.toString() == ToriiTranslateClient.UPLOAD_URL) {
                capturedAuth = request.header("Authorization")
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                capturedMultipart = buffer.readUtf8()
                jsonResponse(
                    request = request,
                    body = """
                        {
                          "image": "data:image/png;base64,$encoded",
                          "context": "Hero meets ally",
                          "credits": 88.5,
                          "metadata": {
                            "credits_used": 1.5,
                            "stack_surcharge": 0.5
                          }
                        }
                    """.trimIndent(),
                    headers = mapOf("success" to "true", "credits" to "88.5"),
                )
            } else {
                jsonResponse(request = request, body = """{"credits": 90.0}""", headers = mapOf("success" to "true"))
            }
        }

        val result = client.translateImage(
            apiKey = "test-key",
            imageBytes = pngBytes,
            options = ToriiTranslationOptions(
                targetLang = "en",
                translator = "gemini-3.1-flash-lite",
                font = "wildwords",
                textAlign = "auto",
            ),
            context = "Previous dialogue",
            knownCreditsBefore = 90.0,
        )

        capturedAuth shouldBe "Bearer test-key"
        capturedMultipart?.contains("name=\"target_lang\"") shouldBe true
        capturedMultipart?.contains("name=\"context\"") shouldBe true
        result.imageBytes shouldBe translatedBytes
        result.creditsUsed shouldBe 1.5
        result.creditsRemaining shouldBe 88.5
        result.stackSurcharge shouldBe 0.5
        result.context shouldBe "Hero meets ally"
    }

    @Test
    fun `derives credits used from balance delta when response omits credits_used`() = runTest {
        val translatedBytes = byteArrayOf(9, 8, 7)
        val encoded = translatedBytes.toByteString().base64()

        val client = createClient { request ->
            when (request.url.toString()) {
                ToriiTranslateClient.CREDITS_URL -> jsonResponse(
                    request = request,
                    body = """{"credits": 50.0}""",
                    headers = mapOf("success" to "true"),
                )
                ToriiTranslateClient.UPLOAD_URL -> jsonResponse(
                    request = request,
                    body = """{"image": "$encoded"}""",
                    headers = mapOf("success" to "true", "credits" to "48.75"),
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val result = client.translateImage(
            apiKey = "test-key",
            imageBytes = pngBytes,
            options = ToriiTranslationOptions(),
        )

        result.imageBytes shouldBe translatedBytes
        result.creditsUsed shouldBe 1.25
        result.creditsRemaining shouldBe 48.75
    }

    @Test
    fun `parses binary image response with credit headers`() = runTest {
        val translatedBytes = byteArrayOf(10, 20, 30, 40)

        val client = createClient { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("success", "true")
                .header("credits", "19.0")
                .header("credits-used", "1.0")
                .body(translatedBytes.toResponseBody("image/png".toMediaType()))
                .build()
        }

        val result = client.translateImage(
            apiKey = "test-key",
            imageBytes = pngBytes,
            options = ToriiTranslationOptions(),
            knownCreditsBefore = 20.0,
        )

        result.imageBytes shouldBe translatedBytes
        result.creditsUsed shouldBe 1.0
        result.creditsRemaining shouldBe 19.0
    }

    @Test
    fun `marks auth and billing errors as fatal for chapter batch`() = runTest {
        val client = createClient { request ->
            jsonResponse(
                request = request,
                code = 401,
                body = """{"error": "Invalid API key"}""",
                headers = mapOf("success" to "false"),
            )
        }

        val error = shouldThrow<ToriiTranslateException> {
            client.translateImage(
                apiKey = "bad-key",
                imageBytes = pngBytes,
                options = ToriiTranslationOptions(),
                knownCreditsBefore = 10.0,
            )
        }

        error.statusCode shouldBe 401
        error.isFatalForBatch shouldBe true
        error.message shouldBe "Invalid API key"
    }

    @Test
    fun `detects png jpeg and webp formats`() {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webpBytes = "RIFF\u0000\u0000\u0000\u0000WEBP".encodeToByteArray()

        ToriiTranslateClient.detectImageFormat(pngBytes).first shouldBe "page.png"
        ToriiTranslateClient.detectImageFormat(jpegBytes).first shouldBe "page.jpg"
        ToriiTranslateClient.detectImageFormat(webpBytes).first shouldBe "page.webp"
    }

    @Test
    fun `formats credits without trailing zeroes`() {
        formatCredits(0.0) shouldBe "0"
        formatCredits(1.0) shouldBe "1"
        formatCredits(1.25) shouldBe "1.25"
        formatCredits(10.500) shouldBe "10.5"
        formatCredits(1.2346) shouldBe "1.235"
    }

    @Test
    fun `caches and retrieves translated images per chapter page and language`(@TempDir tempDir: File) {
        val context = mockk<Context> {
            every { cacheDir } returns tempDir
        }
        val cache = TranslationCache(context)
        val payload = byteArrayOf(42, 43, 44)

        cache.getTranslatedFile(100L, 0, "en") shouldBe null

        val saved = cache.putTranslatedImage(100L, 0, "en", payload)
        saved.readBytes() shouldBe payload
        cache.getTranslatedFile(100L, 0, "en")?.readBytes() shouldBe payload
        cache.getTranslatedFile(100L, 0, "es") shouldBe null

        cache.clearAll()
        cache.getTranslatedFile(100L, 0, "en") shouldBe null
    }
}
