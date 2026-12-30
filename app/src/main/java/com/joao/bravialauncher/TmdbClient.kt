package com.joao.bravialauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class MediaItem(
    val id: String,
    val title: String,
    val genre: String,
    val rating: String,
    val posterUrl: String,
    val mediaType: String,
    val provider: String = "",
    val imdbId: String = ""
) {
    /** Tipo no formato dos links de detalhe ("tv" do TMDB vira "series"). */
    val stremioType: String
        get() = if (mediaType == "tv" || mediaType == "series") "series" else "movie"
}

object TmdbClient {

    private val API_KEY: String = BuildConfig.TMDB_API_KEY

    private val genreMap = mapOf(
        28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia",
        80 to "Crime", 99 to "Documentário", 18 to "Drama", 10751 to "Família",
        14 to "Fantasia", 36 to "História", 27 to "Terror", 10402 to "Música",
        9648 to "Mistério", 10749 to "Romance", 878 to "Ficção", 10770 to "TV",
        53 to "Suspense", 10752 to "Guerra", 37 to "Faroeste",
        10759 to "Ação e Aventura", 10762 to "Infantil", 10765 to "Ficção e Fantasia",
        10766 to "Novela", 10768 to "Guerra e Política"
    )

    suspend fun fetchTrending(page: Int = 1): List<MediaItem> = coroutineScope {
        val movies = async { fetchTrending(page, tv = false) }
        val series = async { fetchTrending(page, tv = true) }
        movies.await() + series.await()
    }

    suspend fun fetchTrending(page: Int, tv: Boolean): List<MediaItem> {
        val type = if (tv) "tv" else "movie"
        return fetchList(
            url = "https://api.themoviedb.org/3/trending/$type/day?api_key=$API_KEY&language=pt-BR&page=${page.coerceAtLeast(1)}",
            defaultMediaType = type
        )
    }

    suspend fun fetchDiscover(page: Int = 1): List<MediaItem> = coroutineScope {
        val movies = async { fetchDiscover(page, tv = false) }
        val series = async { fetchDiscover(page, tv = true) }
        movies.await() + series.await()
    }

    suspend fun fetchDiscover(page: Int, tv: Boolean): List<MediaItem> {
        val type = if (tv) "tv" else "movie"
        // Nas séries, deixa de fora noticiários, reality shows e programas de entrevista
        val filter = if (tv) "&without_genres=10763,10764,10767" else ""
        return fetchList(
            url = "https://api.themoviedb.org/3/discover/$type?api_key=$API_KEY&language=pt-BR&sort_by=popularity.desc&watch_region=BR&with_watch_monetization_types=flatrate$filter&page=${page.coerceAtLeast(1)}",
            defaultMediaType = type
        )
    }

    private val imdbRegex = Regex("tt\\d{5,}")

    fun isValidImdbId(id: String): Boolean = imdbRegex.matches(id)

    /** Busca o IMDb ID via external_ids; retorna "" se não houver ou em caso de falha. */
    suspend fun fetchImdbId(mediaType: String, id: String): String =
        withContext(Dispatchers.IO) {
            if (API_KEY.isBlank()) return@withContext ""
            try {
                val cleanId = id.substringAfterLast("_").filter { it.isDigit() }
                if (cleanId.isBlank()) return@withContext ""
                val type = if (mediaType == "tv" || mediaType == "series") "tv" else "movie"
                val imdb = getJson("https://api.themoviedb.org/3/$type/$cleanId/external_ids?api_key=$API_KEY")
                    ?.optString("imdb_id").orEmpty()
                if (isValidImdbId(imdb)) imdb else ""
            } catch (_: Exception) {
                ""
            }
        }

    suspend fun fetchStreamingProviderBR(mediaType: String, id: String): String =
        withContext(Dispatchers.IO) {
            if (API_KEY.isBlank()) return@withContext ""
            try {
                val cleanId = id.substringAfterLast("_").filter { it.isDigit() }
                if (cleanId.isBlank()) return@withContext ""
                val safeType = if (mediaType == "tv" || mediaType == "series") "tv" else "movie"
                val json = getJson(
                    "https://api.themoviedb.org/3/$safeType/$cleanId/watch/providers?api_key=$API_KEY"
                ) ?: return@withContext ""
                val br = json.optJSONObject("results")?.optJSONObject("BR") ?: return@withContext ""
                val flatrate = br.optJSONArray("flatrate")
                if (flatrate != null && flatrate.length() > 0) {
                    val names = mutableListOf<String>()
                    for (i in 0 until minOf(flatrate.length(), 2)) {
                        val name = flatrate.optJSONObject(i)?.optString("provider_name").orEmpty()
                        if (name.isNotBlank()) names.add(name)
                    }
                    return@withContext names.joinToString(" / ")
                }
                ""
            } catch (_: Exception) {
                ""
            }
        }

    suspend fun fetchTrailerYouTubeKey(mediaType: String, id: String): Pair<String?, String?> =
        withContext(Dispatchers.IO) {
            if (API_KEY.isBlank()) return@withContext null to null
            try {
                val cleanId = id.substringAfterLast("_").filter { it.isDigit() }
                if (cleanId.isBlank()) return@withContext null to null

                val safeType = if (mediaType == "tv" || mediaType == "series") "tv" else "movie"
                val endpoints = listOf(
                    "https://api.themoviedb.org/3/$safeType/$cleanId/videos?api_key=$API_KEY&language=pt-BR",
                    "https://api.themoviedb.org/3/$safeType/$cleanId/videos?api_key=$API_KEY"
                )

                for (endpoint in endpoints) {
                    val json = getJson(endpoint) ?: continue
                    val results = json.optJSONArray("results") ?: continue

                    var fallbackKey: String? = null
                    var fallbackName: String? = null

                    for (i in 0 until results.length()) {
                        val obj = results.optJSONObject(i) ?: continue
                        val site = obj.optString("site")
                        val key = obj.optString("key")
                        if (!site.equals("YouTube", ignoreCase = true) || key.isBlank()) continue

                        val name = obj.optString("name")
                        val type = obj.optString("type")
                        if (type.equals("Trailer", ignoreCase = true)) {
                            return@withContext key to name
                        }
                        if (fallbackKey == null) {
                            fallbackKey = key
                            fallbackName = name
                        }
                    }

                    if (fallbackKey != null) {
                        return@withContext fallbackKey to fallbackName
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
                    val rating = String.format(Locale.US, "%.1f", obj.optDouble("vote_average", 0.0))
                    val mediaType = obj.optString("media_type").ifBlank { defaultMediaType }

                    if (mediaType == "person") continue
                    // Oculta títulos em japonês, chinês (inclui cantonês) e hindi
                    if (obj.optString("original_language") in setOf("ja", "zh", "cn", "hi")) continue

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
