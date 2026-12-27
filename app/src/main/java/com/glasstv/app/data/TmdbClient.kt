package com.glasstv.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class StreamingProvider(
    val displayName: String,
    val searchKeywords: List<String>,
    val accentStart: Long,
    val accentEnd: Long,
    val candidatePackages: List<String>,
) {
    NETFLIX(
        displayName = "Netflix",
        searchKeywords = listOf("netflix"),
        accentStart = 0xFF450A0A,
        accentEnd = 0xFFB91C1C,
        candidatePackages = listOf("com.netflix.mediaclient"),
    ),
    PRIME(
        displayName = "Prime",
        searchKeywords = listOf("amazon prime", "prime video"),
        accentStart = 0xFF0C4A6E,
        accentEnd = 0xFF0284C7,
        candidatePackages = listOf("com.amazon.avod.thirdpartyclient"),
    ),
    HOTSTAR(
        displayName = "Hotstar",
        searchKeywords = listOf("hotstar", "jiohotstar"),
        accentStart = 0xFF1E1B4B,
        accentEnd = 0xFF2563EB,
        candidatePackages = listOf("in.startv.hotstar"),
    ),
}

data class TmdbTitle(
    val id: Int,
    val title: String,
    val overview: String,
    val year: String,
    val rating: String,
    val posterUrl: String?,
)

/**
 * Lightweight TMDB v3 client for region IN watch-provider discovery.
 * Resolves provider IDs dynamically from `/watch/providers/movie` (no hardcoded IDs).
 */
object TmdbClient {
    private const val BASE = "https://api.themoviedb.org/3"
    private const val IMG_BASE = "https://image.tmdb.org/t/p/w500"

    private val providerIdCache = mutableMapOf<StreamingProvider, Int>()
    private val bitmapCache = object : LruCache<String, Bitmap>(24) {}

    suspend fun fetchProviderTitles(
        apiKey: String,
        provider: StreamingProvider,
        region: String = "IN",
    ): Result<List<TmdbTitle>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("TMDB API key not set"))
        }

        try {
            val providerId = providerIdCache[provider] ?: resolveProviderId(cleanKey, provider, region)
            if (providerId == null) {
                return@withContext Result.failure(
                    IllegalStateException("Could not find ${provider.displayName} in TMDB $region providers")
                )
            }
            providerIdCache[provider] = providerId

            val url = "$BASE/discover/movie?api_key=${enc(cleanKey)}&watch_region=$region&with_watch_providers=$providerId&sort_by=popularity.desc&include_adult=false"
            val json = JSONObject(httpGet(url))
            val results = json.optJSONArray("results") ?: return@withContext Result.success(emptyList())
            val list = mutableListOf<TmdbTitle>()
            for (i in 0 until results.length().coerceAtMost(12)) {
                val obj = results.optJSONObject(i) ?: continue
                val release = obj.optString("release_date", "")
                val year = if (release.length >= 4) release.substring(0, 4) else ""
                val posterPath = obj.optString("poster_path", "").takeIf { it.isNotEmpty() && it != "null" }
                list.add(
                    TmdbTitle(
                        id = obj.optInt("id"),
                        title = obj.optString("title", "Untitled"),
                        overview = obj.optString("overview", ""),
                        year = year,
                        rating = String.format("%.1f", obj.optDouble("vote_average", 0.0)),
                        posterUrl = posterPath?.let { "$IMG_BASE$it" },
                    )
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadPosterBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        bitmapCache.get(url)?.let { return@withContext it }
        return@withContext try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
            }
            conn.inputStream.use { input ->
                val bmp = BitmapFactory.decodeStream(input)
                if (bmp != null) bitmapCache.put(url, bmp)
                bmp
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveProviderId(apiKey: String, provider: StreamingProvider, region: String): Int? {
        val url = "$BASE/watch/providers/movie?api_key=${enc(apiKey)}&watch_region=$region"
        val json = JSONObject(httpGet(url))
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val name = obj.optString("provider_name", "").lowercase()
            if (provider.searchKeywords.any { name.contains(it) }) {
                return obj.optInt("provider_id")
            }
        }
        return null
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 12_000
            requestMethod = "GET"
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw IllegalStateException("TMDB HTTP $code")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
