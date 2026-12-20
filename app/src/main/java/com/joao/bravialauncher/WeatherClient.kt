package com.joao.bravialauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL

object WeatherClient {
    // Coordenadas de Altos, PI
    private const val WEATHER_URL =
        "https://api.open-meteo.com/v1/forecast?latitude=-5.0394&longitude=-42.4611&current=temperature_2m&timezone=America%2FFortaleza"

    suspend fun getAltosTemp(): String = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject(URL(WEATHER_URL).readText())
            val temp = json.getJSONObject("current").getDouble("temperature_2m").toInt()
            "${temp}°C • Altos, PI"
        } catch (_: Exception) {
            "--°C • Altos, PI"
        }
    }
}
