package com.joao.bravialauncher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class WatchLaterStore(private val prefs: SharedPreferences) {

    private val key = "watch_later_items"

    fun getAll(): List<MediaItem> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<MediaItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                out.add(
                    MediaItem(
                        id = id,
                        title = o.optString("title", "Sem título"),
                        genre = o.optString("genre", "Título"),
                        rating = o.optString("rating", "0.0"),
                        posterUrl = o.optString("posterUrl", ""),
                        mediaType = o.optString("mediaType", "movie"),
                        provider = o.optString("provider", ""),
                        imdbId = o.optString("imdbId", "")
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun contains(id: String): Boolean = getAll().any { it.id == id }

    fun add(item: MediaItem, providerOverride: String = ""): Boolean {
        val current = getAll().toMutableList()
        val existed = current.any { it.id == item.id }
        current.removeAll { it.id == item.id }
        val resolvedProvider = providerOverride.ifBlank { item.provider }
        current.add(0, item.copy(provider = resolvedProvider))
        save(current)
        return !existed
    }

    fun remove(id: String): Boolean {
        val current = getAll().toMutableList()
        val removed = current.removeAll { it.id == id }
        if (removed) save(current)
        return removed
    }

    /** Grava o IMDb ID de um item já salvo, sem mudar a ordem da lista. */
    fun updateImdbId(id: String, imdbId: String) {
        val current = getAll()
        if (current.none { it.id == id && it.imdbId != imdbId }) return
        save(current.map { if (it.id == id) it.copy(imdbId = imdbId) else it })
    }

    private fun save(items: List<MediaItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            val o = JSONObject()
            o.put("id", item.id)
            o.put("title", item.title)
            o.put("genre", item.genre)
            o.put("rating", item.rating)
            o.put("posterUrl", item.posterUrl)
            o.put("mediaType", item.mediaType)
            o.put("provider", item.provider)
            o.put("imdbId", item.imdbId)
            arr.put(o)
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
