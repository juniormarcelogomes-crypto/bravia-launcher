package com.joao.bravialauncher

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class WeatherSnapshot(
    val tempC: Int?,
    val condition: String,
    val dateLocation: String
)

object WeatherClient {
    // Coordenadas de Altos, PI
    private const val WEATHER_URL =
        "https://api.open-meteo.com/v1/forecast?latitude=-5.0394&longitude=-42.4611&current=temperature_2m,weather_code&timezone=America%2FFortaleza"

    private const val KEY_TEMP = "weather_cached_temp"
    private const val KEY_CONDITION = "weather_cached_condition"

    private val tz = TimeZone.getTimeZone("America/Fortaleza")
    private val localePtBr = Locale("pt", "BR")

    fun formatDateLocation(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("EEE, dd MMM", localePtBr).apply { timeZone = tz }
        val raw = sdf.format(Date(nowMs)).replace(".", "")
        val capitalized = raw.split(" ").joinToString(" ") { part ->
            if (part.isEmpty()) part else part.replaceFirstChar { it.uppercase(localePtBr) }
        }
        return "$capitalized • Altos, PI"
    }

    fun getCached(prefs: SharedPreferences): WeatherSnapshot {
        val hasTemp = prefs.contains(KEY_TEMP)
        val temp = if (hasTemp) prefs.getInt(KEY_TEMP, 0) else null
        val condition = prefs.getString(KEY_CONDITION, null)?.takeIf { it.isNotBlank() }
            ?: if (temp != null) describeCondition(-1, temp) else "Carregando..."
        return WeatherSnapshot(temp, condition, formatDateLocation())
    }

    suspend fun fetchAltosWeather(prefs: SharedPreferences): WeatherSnapshot = withContext(Dispatchers.IO) {
        try {
            val raw = TvImageCache.fetchText(WEATHER_URL, timeoutMs = 7000)
            val current = JSONObject(raw).getJSONObject("current")
            val temp = current.getDouble("temperature_2m").roundToInt()
            val code = current.optInt("weather_code", -1)
            val condition = describeCondition(code, temp)
            prefs.edit()
                .putInt(KEY_TEMP, temp)
                .putString(KEY_CONDITION, condition)
                .apply()
            WeatherSnapshot(temp, condition, formatDateLocation())
        } catch (_: Exception) {
            getCached(prefs).copy(
                condition = prefs.getString(KEY_CONDITION, "Sem conexão") ?: "Sem conexão",
                dateLocation = formatDateLocation()
            )
        }
    }

    private fun describeCondition(wmoCode: Int, tempC: Int): String = when (wmoCode) {
        95, 96, 99 -> "Tempestade"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Chuvoso"
        51, 53, 55, 56, 57 -> "Garoa"
        45, 48 -> "Neblina"
        3 -> "Nublado"
        2 -> "Parc. Nublado"
        1 -> if (tempC >= 33) "Muito Quente" else "Poucas Nuvens"
        0 -> when {
            tempC >= 33 -> "Muito Quente"
            tempC >= 28 -> "Quente e Limpo"
            tempC <= 18 -> "Frio"
            else -> "Céu Limpo"
        }
        else -> when {
            tempC >= 33 -> "Muito Quente"
            tempC >= 28 -> "Quente"
            tempC <= 18 -> "Frio"
            else -> "Agradável"
        }
    }
}
