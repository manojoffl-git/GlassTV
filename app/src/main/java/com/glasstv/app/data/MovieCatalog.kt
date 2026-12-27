package com.glasstv.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class MovieEntry(
    val id: String,
    val title: String,
    val thumbnail: String,
    val video: String,
    val category: String,
    val description: String,
    val year: String,
    val source: String,
    val colorStart: Long = 0xFF0F3D5E,
    val colorEnd: Long = 0xFF1D6FA5,
)

data class WatchProgress(
    val positionMs: Long,
    val durationMs: Long,
) {
    val fraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * Persists per-movie resume timestamps across app restarts.
 */
class WatchHistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("glasstv_watch_history", Context.MODE_PRIVATE)

    fun get(movieId: String): WatchProgress {
        val pos = prefs.getLong("pos_$movieId", 0L)
        val dur = prefs.getLong("dur_$movieId", 0L)
        return WatchProgress(pos, dur)
    }

    fun getAll(ids: List<String>): Map<String, WatchProgress> {
        return ids.associateWith { get(it) }.filterValues { it.positionMs > 0L }
    }

    fun save(movieId: String, positionMs: Long, durationMs: Long) {
        prefs.edit()
            .putLong("pos_$movieId", positionMs.coerceAtLeast(0L))
            .putLong("dur_$movieId", durationMs.coerceAtLeast(0L))
            .apply()
    }

    fun clear(movieId: String) {
        prefs.edit()
            .remove("pos_$movieId")
            .remove("dur_$movieId")
            .apply()
    }
}

/**
 * Loads `catalog.json` (matching the exact plan.md schema) from assets or an optional remote URL,
 * and manages offline MP4 downloads into app-private storage.
 */
class MovieCatalogRepository(private val context: Context) {

    private val palettePairs = listOf(
        0xFF0F3D5E to 0xFF0284C7,
        0xFF31102F to 0xFF9333EA,
        0xFF064E3B to 0xFF10B981,
        0xFF422006 to 0xFFB45309,
        0xFF1E1B4B to 0xFF4338CA,
    )

    fun loadFromAssets(): List<MovieEntry> {
        return try {
            val raw = context.assets.open("catalog.json").bufferedReader().use { it.readText() }
            parseCatalogJson(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseCatalogJson(raw: String): List<MovieEntry> {
        val arr = JSONArray(raw)
        val list = mutableListOf<MovieEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val pair = palettePairs[i % palettePairs.size]
            list.add(
                MovieEntry(
                    id = obj.optString("id", "item_$i"),
                    title = obj.optString("title", "Untitled"),
                    thumbnail = obj.optString("thumbnail", ""),
                    video = obj.optString("video", ""),
                    category = obj.optString("category", "General"),
                    description = obj.optString("description", ""),
                    year = obj.optString("year", ""),
                    source = obj.optString("source", ""),
                    colorStart = pair.first,
                    colorEnd = pair.second,
                )
            )
        }
        return list
    }

    fun getOfflineFile(movie: MovieEntry): File {
        val dir = File(context.filesDir, "movies").apply { mkdirs() }
        return File(dir, "${movie.id}.mp4")
    }

    fun isDownloaded(movie: MovieEntry): Boolean {
        val f = getOfflineFile(movie)
        return f.exists() && f.length() > 1024L
    }

    suspend fun downloadMovie(movie: MovieEntry): File? = withContext(Dispatchers.IO) {
        if (!movie.video.startsWith("http://") && !movie.video.startsWith("https://")) {
            return@withContext null
        }
        val dest = getOfflineFile(movie)
        val tmp = File(dest.parentFile, "${movie.id}.tmp")
        return@withContext try {
            val conn = (URL(movie.video).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
            }
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            dest
        } catch (_: Exception) {
            if (tmp.exists()) tmp.delete()
            null
        }
    }
}
