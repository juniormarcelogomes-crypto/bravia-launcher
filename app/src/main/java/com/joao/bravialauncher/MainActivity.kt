package com.joao.bravialauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class MediaItem(
    val id: String,
    val title: String,
    val genre: String,
    val rating: String,
    val posterUrl: String,
    val mediaType: String
)

object TmdbClient {

    // Cole sua chave v3 do TMDB entre as aspas abaixo
    private const val API_KEY = "SUA_CHAVE_TMDB_AQUI"

    private val genreMap = mapOf(
        28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia",
        80 to "Crime", 99 to "Documentário", 18 to "Drama", 10751 to "Família",
        14 to "Fantasia", 36 to "História", 27 to "Terror", 10402 to "Música",
        9648 to "Mistério", 10749 to "Romance", 878 to "Ficção", 10770 to "TV",
        53 to "Suspense", 10752 to "Guerra", 37 to "Faroeste"
    )

    suspend fun fetchTrending(page: Int = 1): List<MediaItem> =
        fetchList(
            url = "https://api.themoviedb.org/3/trending/all/day?api_key=$API_KEY&language=pt-BR&page=${page.coerceAtLeast(1)}",
            defaultMediaType = "movie"
        )

    suspend fun fetchDiscover(page: Int = 1): List<MediaItem> =
        fetchList(
            url = "https://api.themoviedb.org/3/discover/movie?api_key=$API_KEY&language=pt-BR&sort_by=popularity.desc&page=${page.coerceAtLeast(1)}",
            defaultMediaType = "movie"
        )

    suspend fun fetchTrailerYouTubeKey(mediaType: String, id: String): Pair<String?, String?> =
        withContext(Dispatchers.IO) {
            if (API_KEY.isBlank()) return@withContext null to null
            try {
                val safeType = if (mediaType == "tv") "tv" else "movie"
                val json = getJson(
                    "https://api.themoviedb.org/3/$safeType/$id/videos?api_key=$API_KEY&language=pt-BR"
                ) ?: return@withContext null to null
                val results = json.optJSONArray("results") ?: return@withContext null to null
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    if (obj.optString("site") == "YouTube") {
                        val key = obj.optString("key")
                        if (key.isNotBlank()) return@withContext key to obj.optString("name")
                    }
                }
                null to null
            } catch (_: Exception) {
                null to null
            }
        }

    private suspend fun fetchList(url: String, defaultMediaType: String): List<MediaItem> =
        withContext(Dispatchers.IO) {
            if (API_KEY.isBlank()) return@withContext emptyList()
            try {
                val root = getJson(url) ?: return@withContext emptyList()
                val results = root.optJSONArray("results") ?: return@withContext emptyList()
                val out = mutableListOf<MediaItem>()
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", -1)
                    if (id == -1) continue
                    val title = obj.optString("title").ifBlank {
                        obj.optString("name").ifBlank { "Sem título" }
                    }
                    val posterPath = obj.optString("poster_path")
                    val posterUrl = if (posterPath.isNotBlank()) {
                        "https://image.tmdb.org/t/p/w342$posterPath"
                    } else {
                        ""
                    }
                    val genreIds = obj.optJSONArray("genre_ids")
                    val firstGenreId = genreIds?.optInt(0, -1) ?: -1
                    val genre = genreMap[firstGenreId] ?: "Título"
                    val rating = String.format("%.1f", obj.optDouble("vote_average", 0.0))
                    val mediaType = obj.optString("media_type").ifBlank { defaultMediaType }

                    out.add(
                        MediaItem(
                            id = "${mediaType}_$id",
                            title = title,
                            genre = genre,
                            rating = rating,
                            posterUrl = posterUrl,
                            mediaType = mediaType
                        )
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }

    private fun getJson(urlString: String): JSONObject? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 7000
        }
        return try {
            if (conn.responseCode !in 200..299) {
                null
            } else {
                conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            }
        } finally {
            conn.disconnect()
        }
    }
}
