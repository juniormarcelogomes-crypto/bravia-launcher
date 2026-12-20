package com.joao.bravialauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL

data class MediaItem(
    val id: Int,
    val title: String,
    val mediaType: String, // "movie" ou "tv"
    val genre: String,
    val providerName: String,
    val isBrazilianAudioLikely: Boolean,
    val rating: String
)

object TmdbClient {
    // Substitua pela sua chave gratuita v3 do TMDB (themoviedb.org)
    var apiKey: String = "SUA_CHAVE_TMDB_AQUI"

    private val genreMap = mapOf(
        28 to "Ação", 12 to "Aventura", 16 to "Animação", 35 to "Comédia",
        80 to "Crime", 99 to "Documentário", 18 to "Drama", 14 to "Fantasia",
        27 to "Terror", 10749 to "Romance", 878 to "Ficção Científica", 53 to "Suspense"
    )

    suspend fun fetchTrending(): List<MediaItem> = withContext(Dispatchers.IO) {
        if (apiKey == "SUA_CHAVE_TMDB_AQUI" || apiKey.isBlank()) {
            return@withContext emptyList()
        }
        try {
            val url = "https://api.themoviedb.org/3/trending/all/week?language=pt-BR&api_key=$apiKey"
            val arr = JSONObject(URL(url).readText()).getJSONArray("results")
            val list = mutableListOf<MediaItem>()

            for (i in 0 until minOf(arr.length(), 10)) {
                val obj = arr.getJSONObject(i)
                val type = obj.optString("media_type", "movie")
                if (type != "movie" && type != "tv") continue
                val id = obj.getInt("id")
                val title = if (type == "movie") obj.optString("title") else obj.optString("name")
                val lang = obj.optString("original_language", "")
                val gIds = obj.optJSONArray("genre_ids")
                val genreName = if (gIds != null && gIds.length() > 0) {
                    genreMap[gIds.getInt(0)] ?: "Filme/Série"
                } else "Destaque"
                val rating = String.format("%.1f", obj.optDouble("vote_average", 0.0))

                val provider = fetchBrProvider(type, id)
                list.add(
                    MediaItem(
                        id = id,
                        title = title,
                        mediaType = type,
                        genre = genreName,
                        providerName = provider,
                        isBrazilianAudioLikely = (lang == "pt" || provider.isNotEmpty()),
                        rating = rating
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchDiscover(providerFilterId: String? = null): List<MediaItem> =
        withContext(Dispatchers.IO) {
            if (apiKey == "SUA_CHAVE_TMDB_AQUI" || apiKey.isBlank()) return@withContext emptyList()
            try {
                // 8 = Netflix, 119 = Prime Video, 307 = Globoplay
                val providers = providerFilterId ?: "8|119|307"
                val url =
                    "https://api.themoviedb.org/3/discover/movie?language=pt-BR&watch_region=BR&with_watch_monetization_types=flatrate&with_watch_providers=$providers&sort_by=vote_average.desc&vote_count.gte=200&api_key=$apiKey"
                val arr = JSONObject(URL(url).readText()).getJSONArray("results")
                val list = mutableListOf<MediaItem>()
                for (i in 0 until minOf(arr.length(), 10)) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.getInt("id")
                    val title = obj.optString("title")
                    val gIds = obj.optJSONArray("genre_ids")
                    val genreName = if (gIds != null && gIds.length() > 0) {
                        genreMap[gIds.getInt(0)] ?: "Indicação"
                    } else "Indicação"
                    val rating = String.format("%.1f", obj.optDouble("vote_average", 0.0))
                    val provider = fetchBrProvider("movie", id)
                    list.add(
                        MediaItem(id, title, "movie", genreName, provider, true, rating)
                    )
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }

    private fun fetchBrProvider(type: String, id: Int): String {
        return try {
            val url = "https://api.themoviedb.org/3/$type/$id/watch/providers?api_key=$apiKey"
            val br = JSONObject(URL(url).readText()).getJSONObject("results").optJSONObject("BR")
            val flatrate = br?.optJSONArray("flatrate")
            if (flatrate != null && flatrate.length() > 0) {
                flatrate.getJSONObject(0).optString("provider_name", "")
            } else ""
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun fetchTrailerYouTubeKey(type: String, id: Int): Pair<String?, Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val urlPt = "https://api.themoviedb.org/3/$type/$id/videos?language=pt-BR&api_key=$apiKey"
                val keyPt = extractTrailerKey(JSONObject(URL(urlPt).readText()))
                if (keyPt != null) return@withContext Pair(keyPt, true)

                val urlEn = "https://api.themoviedb.org/3/$type/$id/videos?language=en-US&api_key=$apiKey"
                val keyEn = extractTrailerKey(JSONObject(URL(urlEn).readText()))
                Pair(keyEn, false)
            } catch (_: Exception) {
                Pair(null, false)
            }
        }

    private fun extractTrailerKey(json: JSONObject): String? {
        val arr = json.optJSONArray("results") ?: return null
        for (i in 0 until arr.length()) {
            val v = arr.getJSONObject(i)
            if (v.optString("site") == "YouTube" && v.optString("type") == "Trailer") {
                return v.optString("key")
            }
        }
        return null
    }
}
