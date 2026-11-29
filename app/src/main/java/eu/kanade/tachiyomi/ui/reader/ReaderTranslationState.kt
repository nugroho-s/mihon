package eu.kanade.tachiyomi.ui.reader

import androidx.compose.runtime.Immutable
import java.math.BigDecimal
import java.math.RoundingMode

enum class PendingTranslationAction {
    NONE,
    PAGE,
    CHAPTER,
}

@Immutable
sealed interface TranslationScope {
    @Immutable
    data class SinglePage(val pageNumber: Int) : TranslationScope

    @Immutable
    data class Chapter(val totalPages: Int) : TranslationScope
}

@Immutable
data class TranslationProgress(
    val scope: TranslationScope,
    val currentPageNumber: Int,
    val completedPages: Int,
    val totalPages: Int,
    val creditsUsedSoFar: Double? = null,
) {
    val fraction: Float?
        get() = if (totalPages > 1) {
            (completedPages.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

@Immutable
data class TranslationSummary(
    val scope: TranslationScope,
    val translatedPages: Int,
    val skippedCachedPages: Int = 0,
    val failedPages: Int = 0,
    val creditsUsed: Double? = null,
    val creditsRemaining: Double? = null,
    val stackSurcharge: Double? = null,
    val targetLang: String,
    val model: String,
    val cancelled: Boolean = false,
    val errorMessage: String? = null,
)

fun formatCredits(value: Double): String {
    val rounded = BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP)
    if (rounded.compareTo(BigDecimal.ZERO) == 0) return "0"
    return rounded.stripTrailingZeros().toPlainString()
}
