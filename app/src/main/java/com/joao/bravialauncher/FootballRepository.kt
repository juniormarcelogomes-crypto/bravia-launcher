package com.joao.bravialauncher

import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class FootballMatch(
    val league: String,
    val flag: String,
    val date: String,
    val time: String,
    val home: String,
    val away: String,
    val channels: List<String>,
    val homeLogo: String = "",
    val awayLogo: String = "",
    val leagueLogo: String = "",
    val youtubeLiveUrl: String? = null,
    val youtubeChannelUrl: String? = null,
    val youtubeBroadcaster: String? = null
) {
    val hasYouTube: Boolean
        get() = youtubeLiveUrl != null || youtubeChannelUrl != null
    val stableKey: String
        get() = "${FootballRepository.normName(home)}_${FootballRepository.normName(away)}_${date.trim()}_${time.trim()}"
}

data class FlamengoLiveState(
    val leagueName: String,
    val leagueLogo: String,
    val homeName: String,
    val awayName: String,
    val homeLogo: String,
    val awayLogo: String,
    val homeGoals: Int?,
    val awayGoals: Int?,
    val statusShort: String,
    val elapsed: Int?,
    val timestampMs: Long?
) {
    val isLive: Boolean
        get() = statusShort in setOf("1H", "2H", "HT", "ET", "BT", "P", "LIVE")

    val isFinished: Boolean
        get() = statusShort in setOf("FT", "AET", "PEN")

    fun toJson(): String {
        val o = JSONObject()
        o.put("leagueName", leagueName)
        o.put("leagueLogo", leagueLogo)
        o.put("homeName", homeName)
        o.put("awayName", awayName)
        o.put("homeLogo", homeLogo)
        o.put("awayLogo", awayLogo)
        o.put("homeGoals", homeGoals ?: JSONObject.NULL)
        o.put("awayGoals", awayGoals ?: JSONObject.NULL)
        o.put("statusShort", statusShort)
        o.put("elapsed", elapsed ?: JSONObject.NULL)
        o.put("timestampMs", timestampMs ?: JSONObject.NULL)
        return o.toString()
    }
}

object FootballRepository {

    const val MATCHES_URL =
        "https://raw.githubusercontent.com/juniormarcelogomes-crypto/guia-de-transmissoes/main/jogos.json"
    // Sem link no guia, abre a página de lives do canal
    private const val CAZETV_URL = "https://www.youtube.com/@CazeTV/streams"
    const val FLAMENGO_TEAM_ID = 127
    const val FLAMENGO_LOGO_URL = "https://media.api-sports.io/football/teams/127.png"

    private val tzBr = TimeZone.getTimeZone("America/Sao_Paulo")
    private val localePtBr = Locale("pt", "BR")
    private val badgeMutex = Mutex()
    @Volatile private var lastTheSportsDbQueryMs = 0L

    private val presetClubLogos = mapOf(
        "flamengo" to FLAMENGO_LOGO_URL,
        "palmeiras" to "https://media.api-sports.io/football/teams/121.png",
        "corinthians" to "https://media.api-sports.io/football/teams/131.png",
        "sao paulo" to "https://media.api-sports.io/football/teams/126.png",
        "vasco" to "https://media.api-sports.io/football/teams/133.png",
        "botafogo" to "https://media.api-sports.io/football/teams/120.png",
        "fluminense" to "https://media.api-sports.io/football/teams/124.png",
        "gremio" to "https://media.api-sports.io/football/teams/130.png",
        "internacional" to "https://media.api-sports.io/football/teams/119.png",
        "cruzeiro" to "https://media.api-sports.io/football/teams/135.png",
        "atletico mineiro" to "https://media.api-sports.io/football/teams/1062.png",
        "atletico mg" to "https://media.api-sports.io/football/teams/1062.png",
        "santos" to "https://media.api-sports.io/football/teams/128.png",
        "bahia" to "https://media.api-sports.io/football/teams/118.png",
        "fortaleza" to "https://media.api-sports.io/football/teams/154.png"
    )

    private val ignoredTokens = setOf(
        "fc", "cf", "sc", "ac", "ec", "cr", "de", "da", "do", "clube", "club", "sport", "esporte",
        "atletico", "athletic", "real", "united", "city", "saint", "sao", "san"
    )

    fun normName(s: String): String {
        val noAccents = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noAccents.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    fun isFlamengoMatch(m: FootballMatch): Boolean =
        normName(m.home).contains("flamengo") || normName(m.away).contains("flamengo")

    fun todayKeyBr(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tzBr }.format(Date(nowMs))

    fun parseJogosJson(rawJson: String): List<FootballMatch> {
        val root = JSONObject(rawJson)
        val out = mutableListOf<FootballMatch>()
        val seenKeys = mutableSetOf<String>()

        fun readArray(name: String) {
            val arr = root.optJSONArray(name) ?: return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val home = obj.optString("home").trim()
                val away = obj.optString("away").trim()
                if (home.isBlank() || away.isBlank()) continue

                val chArr = obj.optJSONArray("channels")
                val channels = mutableListOf<String>()
                if (chArr != null) {
                    for (j in 0 until chArr.length()) {
                        val c = chArr.optString(j).trim()
                        if (c.isNotBlank() && c !in channels) channels.add(c)
                    }
                }

                val match = FootballMatch(
                    league = obj.optString("league").trim().ifBlank { "Futebol" },
                    flag = obj.optString("flag").trim(),
                    date = obj.optString("date").trim(),
                    time = obj.optString("time").trim(),
                    home = home,
                    away = away,
                    channels = channels,
                    homeLogo = obj.optString("home_logo").ifBlank { obj.optString("homeLogo") }.trim(),
                    awayLogo = obj.optString("away_logo").ifBlank { obj.optString("awayLogo") }.trim(),
                    leagueLogo = obj.optString("league_logo").ifBlank { obj.optString("leagueLogo") }.trim(),
                    youtubeLiveUrl = optText(obj, "youtubeLiveUrl"),
                    youtubeChannelUrl = optText(obj, "youtubeChannelUrl")
                        ?: CAZETV_URL.takeIf { channels.any { normName(it) == "cazetv" } },
                    youtubeBroadcaster = optText(obj, "youtubeBroadcaster")
                        ?: "CazéTV".takeIf { channels.any { normName(it) == "cazetv" } }
                )
                if (seenKeys.add(match.stableKey)) {
                    out.add(match)
                } else {
                    // Duplicado (pinned + matches): aproveita os links que faltarem.
                    val i2 = out.indexOfFirst { it.stableKey == match.stableKey }
                    val old = out[i2]
                    out[i2] = old.copy(
                        youtubeLiveUrl = old.youtubeLiveUrl ?: match.youtubeLiveUrl,
                        youtubeChannelUrl = old.youtubeChannelUrl ?: match.youtubeChannelUrl,
                        youtubeBroadcaster = old.youtubeBroadcaster ?: match.youtubeBroadcaster
                    )
                }
            }
        }

        // Mescla pinned_matches + matches sem duplicatas nem inconsistências.
        readArray("pinned_matches")
        readArray("matches")
        return out
    }

    private fun optText(obj: JSONObject, name: String): String? =
        if (obj.isNull(name)) null else obj.optString(name).trim().ifBlank { null }

    /**
     * Faz o casamento seguro entre o registro do Flamengo em jogos.json e o estado da API-Football.
     * Só mescla se o adversário bater ou se a data for o mesmo dia — nunca mistura jogos distintos.
     */
    fun findMatchingFlamengoJson(
        allMatches: List<FootballMatch>,
        live: FlamengoLiveState?
    ): FootballMatch? {
        val flaMatches = allMatches.filter { isFlamengoMatch(it) }
        if (flaMatches.isEmpty()) return null
        if (live == null) return flaMatches.first()

        val opponentRaw = if (normName(live.homeName).contains("flamengo")) live.awayName else live.homeName
        val oppTokens = normName(opponentRaw)
            .split(" ")
            .filter { it.length >= 3 && it !in ignoredTokens }

        // 1) Correspondência forte por token distintivo do adversário.
        if (oppTokens.isNotEmpty()) {
            val matchedByOpp = flaMatches.firstOrNull { m ->
                val haystack = normName(m.home + " " + m.away)
                oppTokens.any { token -> haystack.contains(token) }
            }
            if (matchedByOpp != null) return matchedByOpp
        }

        // 2) Correspondência por mesma data no fuso de Brasília.
        val liveTs = live.timestampMs
        if (liveTs != null) {
            val liveDay = SimpleDateFormat("dd/MM", Locale.US).apply { timeZone = tzBr }.format(Date(liveTs))
            val byDate = flaMatches.firstOrNull { m ->
                val parsed = parseMatchDayMonth(m.date)
                parsed != null && String.format(Locale.US, "%02d/%02d", parsed.first, parsed.second) == liveDay
            }
            if (byDate != null) return byDate
        }

        return null
    }

    /** true se a data do jogo já passou. Datas "dd/MM" usam o ano mais próximo de hoje. */
    fun isPastMatch(m: FootballMatch): Boolean {
        val d = m.date.trim().lowercase(localePtBr)
        if (d.contains("ontem")) return true
        val today = Calendar.getInstance(tzBr)
        val iso = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(d)
        val br = Regex("(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?").find(d)
        val date = today.clone() as Calendar
        if (iso != null) {
            val (y, mo, day) = iso.destructured
            date.set(y.toInt(), mo.toInt() - 1, day.toInt())
        } else if (br != null) {
            val (day, mo, y) = br.destructured
            val year = y.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            date.set(year ?: today.get(Calendar.YEAR), mo.toInt() - 1, day.toInt())
            if (year == null) {
                // Virada de ano: em dezembro, "05/01" é do ano seguinte.
                val diff = mo.toInt() - 1 - today.get(Calendar.MONTH)
                if (diff < -6) date.add(Calendar.YEAR, 1)
                if (diff > 6) date.add(Calendar.YEAR, -1)
            }
        } else {
            return false
        }
        return date.before(today) && (date.get(Calendar.YEAR) != today.get(Calendar.YEAR) ||
            date.get(Calendar.DAY_OF_YEAR) != today.get(Calendar.DAY_OF_YEAR))
    }

    fun isMatchToday(m: FootballMatch): Boolean? {
        val d = m.date.trim().lowercase(localePtBr)
        if (d.isBlank()) return null
        if (d.contains("hoje")) return true
        if (d.contains("amanh") || d.contains("ontem")) return false

        val cal = Calendar.getInstance(tzBr)
        val todayY = cal.get(Calendar.YEAR)
        val todayM = cal.get(Calendar.MONTH) + 1
        val todayD = cal.get(Calendar.DAY_OF_MONTH)

        val iso = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(d)
        if (iso != null) {
            return iso.groupValues[1].toInt() == todayY &&
                iso.groupValues[2].toInt() == todayM &&
                iso.groupValues[3].toInt() == todayD
        }
        val br = Regex("(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?").find(d)
        if (br != null) {
            val dd = br.groupValues[1].toInt()
            val mm = br.groupValues[2].toInt()
            val yRaw = br.groupValues[3]
            val yy = when {
                yRaw.isEmpty() -> todayY
                yRaw.length == 2 -> 2000 + yRaw.toInt()
                else -> yRaw.toInt()
            }
            return yy == todayY && mm == todayM && dd == todayD
        }
        return null
    }

    private fun parseMatchDayMonth(dateStr: String): Pair<Int, Int>? {
        val d = dateStr.trim()
        val br = Regex("(\\d{1,2})/(\\d{1,2})").find(d)
        if (br != null) return br.groupValues[1].toInt() to br.groupValues[2].toInt()
        val iso = Regex("\\d{4}-(\\d{1,2})-(\\d{1,2})").find(d)
        if (iso != null) return iso.groupValues[2].toInt() to iso.groupValues[1].toInt()
        return null
    }

    private fun kickoffMs(m: FootballMatch): Long? {
        val t = Regex("(\\d{1,2})\\s*[:hH]\\s*(\\d{2})?").find(m.time) ?: return null
        val cal = Calendar.getInstance(tzBr)
        if (isMatchToday(m) == false) {
            if (m.date.lowercase(localePtBr).contains("amanh")) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            } else {
                val (day, month) = parseMatchDayMonth(m.date) ?: return null
                val now = cal.get(Calendar.MONTH)
                cal.set(Calendar.MONTH, month - 1)
                cal.set(Calendar.DAY_OF_MONTH, day)
                if (month - 1 - now < -6) cal.add(Calendar.YEAR, 1)
            }
        }
        cal.set(Calendar.HOUR_OF_DAY, t.groupValues[1].toInt())
        cal.set(Calendar.MINUTE, t.groupValues[2].toIntOrNull() ?: 0)
        cal.set(Calendar.SECOND, 0)
        return cal.timeInMillis
    }

    fun sortKey(m: FootballMatch): Long = kickoffMs(m) ?: Long.MAX_VALUE

    /** Estimativa pelo horário (Brasília): um jogo dura cerca de 2h15 com intervalo. */
    fun statusByTime(m: FootballMatch): String? {
        val start = kickoffMs(m) ?: return null
        val elapsed = System.currentTimeMillis() - start
        return when {
            elapsed < 0 -> null
            elapsed < 135 * 60 * 1000L -> "● EM ANDAMENTO"
            else -> "ENCERRADO"
        }
    }

    fun parseFlamengoLiveJson(raw: String): FlamengoLiveState? = try {
        val o = JSONObject(raw)
        FlamengoLiveState(
            leagueName = o.optString("leagueName", ""),
            leagueLogo = o.optString("leagueLogo", ""),
            homeName = o.optString("homeName", "Flamengo").ifBlank { "Flamengo" },
            awayName = o.optString("awayName", ""),
            homeLogo = o.optString("homeLogo", ""),
            awayLogo = o.optString("awayLogo", ""),
            homeGoals = if (o.isNull("homeGoals")) null else o.optInt("homeGoals"),
            awayGoals = if (o.isNull("awayGoals")) null else o.optInt("awayGoals"),
            statusShort = o.optString("statusShort", "NS"),
            elapsed = if (o.isNull("elapsed")) null else o.optInt("elapsed"),
            timestampMs = if (o.isNull("timestampMs")) null else o.optLong("timestampMs")
        )
    } catch (_: Exception) {
        null
    }

    fun fetchFlamengoFromApi(
        prefs: SharedPreferences,
        apiFootballKey: String,
        dayKey: String,
        currentCount: Int,
        nowMs: Long,
        useTodayQuery: Boolean
    ): FlamengoLiveState? {
        if (apiFootballKey.isBlank() || apiFootballKey.startsWith("COLE_")) return null
        var conn: HttpURLConnection? = null
        return try {
            // Plano gratuito não aceita "next": busca por data e filtra o Flamengo
            val query = "date=$dayKey&timezone=America/Sao_Paulo"
            val c = (URL("https://v3.football.api-sports.io/fixtures?$query").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("x-apisports-key", apiFootballKey)
            }
            conn = c
            val code = c.responseCode
            prefs.edit()
                .putLong("flamengo_api_last_fetch", nowMs)
                .putString("flamengo_api_day", dayKey)
                .putInt("flamengo_api_count", currentCount + 1)
                .apply()

            if (code !in 200..299) return null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val resp = JSONObject(body).optJSONArray("response") ?: return null
            val fixtureObj = (0 until resp.length()).map { resp.getJSONObject(it) }.firstOrNull { f ->
                val t = f.getJSONObject("teams")
                t.getJSONObject("home").optInt("id") == FLAMENGO_TEAM_ID ||
                    t.getJSONObject("away").optInt("id") == FLAMENGO_TEAM_ID
            } ?: return null
            val leagueObj = fixtureObj.optJSONObject("league")
            val fixture = fixtureObj.getJSONObject("fixture")
            val status = fixture.getJSONObject("status")
            val teams = fixtureObj.getJSONObject("teams")
            val home = teams.getJSONObject("home")
            val away = teams.getJSONObject("away")
            val goals = fixtureObj.getJSONObject("goals")

            FlamengoLiveState(
                leagueName = leagueObj?.optString("name", "").orEmpty(),
                leagueLogo = leagueObj?.optString("logo", "").orEmpty(),
                homeName = home.optString("name", "Flamengo"),
                awayName = away.optString("name", "Adversário"),
                homeLogo = home.optString("logo", ""),
                awayLogo = away.optString("logo", ""),
                homeGoals = if (goals.isNull("home")) null else goals.optInt("home"),
                awayGoals = if (goals.isNull("away")) null else goals.optInt("away"),
                statusShort = status.optString("short", "NS"),
                elapsed = if (status.isNull("elapsed")) null else status.optInt("elapsed"),
                timestampMs = parseIsoToMillis(fixture.optString("date", ""))
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun presetLogoFor(teamName: String): String? {
        val n = normName(teamName)
        return presetClubLogos.entries.firstOrNull { n.contains(it.key) }?.value
    }

    suspend fun resolveBadgeUrl(
        prefs: SharedPreferences,
        apiFootballKey: String,
        teamName: String
    ): String? = badgeMutex.withLock {
        val normalized = normName(teamName)
        if (normalized.isBlank()) return@withLock null
        val prefKey = "badge_" + normalized.replace(" ", "_")

        presetLogoFor(teamName)?.let { return@withLock it }

        val stored = prefs.getString(prefKey, null)
        if (stored != null) {
            if (stored.startsWith("http")) return@withLock stored
            if (stored.startsWith("-|")) {
                val ts = stored.substring(2).toLongOrNull() ?: 0L
                if (System.currentTimeMillis() - ts < 12 * 60 * 60 * 1000L) return@withLock null
            }
        }

        var gotAnswer = false
        var found: String? = null

        // Rate-limit gentil apenas entre chamadas externas seguidas (não atrasa se já achou!)
        val waitMs = 350L - (System.currentTimeMillis() - lastTheSportsDbQueryMs)
        if (waitMs > 0L) kotlinx.coroutines.delay(waitMs)
        lastTheSportsDbQueryMs = System.currentTimeMillis()

        // 1) TheSportsDB (gratuito, sem gastar cota da API-Football)
        try {
            val q = URLEncoder.encode(teamName, "UTF-8")
            val raw = TvImageCache.fetchText(
                "https://www.thesportsdb.com/api/v1/json/3/searchteams.php?t=$q",
                timeoutMs = 7000
            )
            gotAnswer = true
            val teams = JSONObject(raw).optJSONArray("teams")
            if (teams != null) {
                for (i in 0 until teams.length()) {
                    val t = teams.optJSONObject(i) ?: continue
                    if (!t.optString("strSport").equals("Soccer", ignoreCase = true)) continue
                    val b = t.optString("strBadge").ifBlank { t.optString("strTeamBadge") }
                    if (b.startsWith("http")) {
                        found = b
                        break
                    }
                }
            }
        } catch (_: Exception) {
            // tenta a fonte seguinte
        }

        // 2) Fallback API-Football (somente se não achou no TheSportsDB e dentro da cota)
        if (found == null && apiFootballKey.isNotBlank() && !apiFootballKey.startsWith("COLE_") && normalized.length >= 3) {
            val dayKey = todayKeyBr()
            val savedDay = prefs.getString("flamengo_api_day", "")
            val count = if (savedDay == dayKey) prefs.getInt("flamengo_api_count", 0) else 0
            if (count < 75) {
                var conn: HttpURLConnection? = null
                try {
                    val q = URLEncoder.encode(normalized, "UTF-8")
                    val c = (URL("https://v3.football.api-sports.io/teams?search=$q").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 7000
                        readTimeout = 7000
                        requestMethod = "GET"
                        setRequestProperty("x-apisports-key", apiFootballKey)
                    }
                    conn = c
                    val code = c.responseCode
                    prefs.edit()
                        .putString("flamengo_api_day", dayKey)
                        .putInt("flamengo_api_count", count + 1)
                        .apply()
                    if (code in 200..299) {
                        gotAnswer = true
                        val body = c.inputStream.bufferedReader().use { it.readText() }
                        val arr = JSONObject(body).optJSONArray("response")
                        if (arr != null && arr.length() > 0) {
                            val logo = arr.getJSONObject(0).getJSONObject("team").optString("logo")
                            if (logo.startsWith("http")) found = logo
                        }
                    }
                } catch (_: Exception) {
                    // ignora falha de rede
                } finally {
                    conn?.disconnect()
                }
            }
        }

        if (found != null) {
            prefs.edit().putString(prefKey, found).apply()
        } else if (gotAnswer) {
            prefs.edit().putString(prefKey, "-|" + System.currentTimeMillis()).apply()
        }
        found
    }

    fun parseIsoToMillis(iso: String): Long? {
        if (iso.isBlank()) return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (p in patterns) {
            try {
                val sdf = SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(iso)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // tenta o próximo padrão
            }
        }
        return null
    }

    fun formatKickoff(ms: Long): String {
        val sdf = SimpleDateFormat("EEE dd/MM • HH:mm", localePtBr).apply { timeZone = tzBr }
        return sdf.format(Date(ms)).replace(".", "").replaceFirstChar { it.uppercase(localePtBr) }
    }
}
