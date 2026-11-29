package eu.kanade.tachiyomi.data.translation

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.io.IOException

/**
 * Disk cache for AI-translated chapter page images so originals stay untouched and toggling
 * translation on/off or revisiting pages does not spend additional credits.
 */
@Inject
@SingleIn(AppScope::class)
class TranslationCache(
    private val context: Context,
) {

    private val cacheDir: File by lazy {
        File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
    }

    fun getTranslatedFile(chapterId: Long, pageIndex: Int, targetLang: String): File? {
        val file = buildFile(chapterId, pageIndex, targetLang)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun putTranslatedImage(
        chapterId: Long,
        pageIndex: Int,
        targetLang: String,
        imageBytes: ByteArray,
    ): File {
        val target = buildFile(chapterId, pageIndex, targetLang)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            tmp.writeBytes(imageBytes)
            if (target.exists()) {
                target.delete()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    fun clearAll() {
        cacheDir.deleteRecursively()
    }

    private fun buildFile(chapterId: Long, pageIndex: Int, targetLang: String): File {
        val safeLang = targetLang.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
        val chapterDir = File(cacheDir, "${chapterId}_$safeLang")
        return File(chapterDir, "page_$pageIndex.img")
    }

    companion object {
        private const val CACHE_DIR = "translation_cache"
    }
}
