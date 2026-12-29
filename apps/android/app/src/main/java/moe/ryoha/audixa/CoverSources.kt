package moe.ryoha.audixa

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class CoverSource(val request: ImageRequest?)

private val missingCover = CoverSource(null)
internal val LocalCoverSources = compositionLocalOf<CoverSources?> { null }

/** One immutable request per work and catalog revision. Coil owns the decoded bitmaps. */
internal class CoverSources(private val context: Context) {
    private val sources = LruCache<String, CoverSource>(512)

    fun cached(workId: String): CoverSource? = sources.get(workId)

    suspend fun resolve(workId: String): CoverSource =
        cached(workId) ?: withContext(Dispatchers.IO) {
            cached(workId) ?: find(workId).also { sources.put(workId, it) }
        }

    private fun image(model: Any, cacheKey: String) = CoverSource(
        ImageRequest.Builder(context)
            .data(model)
            .memoryCacheKey(cacheKey)
            .crossfade(false)
            .build()
    )

    private fun find(workId: String): CoverSource {
        val directory = File(context.filesDir, "assets/covers/$workId")
        for (name in listOf("front.jpg", "front.png", "front.webp")) {
            val file = File(directory, name)
            if (file.isFile) {
                return image(file, "cover:$workId:$name:${file.length()}:${file.lastModified()}")
            }
        }
        if (!BuildConfig.DEBUG) return missingCover
        val path = "covers/$workId/front.jpg"
        return try {
            context.assets.open(path).close()
            image("file:///android_asset/$path", "mock:$workId")
        } catch (_: IOException) {
            missingCover
        }
    }
}

@Composable
internal fun rememberCoverSource(workId: String?): CoverSource? {
    if (workId.isNullOrBlank()) return missingCover
    val sources = LocalCoverSources.current ?: run {
        val context = LocalContext.current
        remember(context) { CoverSources(context.applicationContext) }
    }
    sources.cached(workId)?.let { return it }
    var source by remember(sources, workId) { mutableStateOf<CoverSource?>(null) }
    LaunchedEffect(sources, workId) { source = sources.resolve(workId) }
    return source
}
