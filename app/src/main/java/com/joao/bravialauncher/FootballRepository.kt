package com.joao.bravialauncher

import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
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
    val youtubeBroadcaster: String? = null,
    val highlightsUrl: String? = null,
    val score: String? = null
) {
    val hasYouTube: Boolean
        get() = youtubeLiveUrl != null || youtubeChannelUrl != null
    val stableKey: String
        get() = "${FootballRepository.normName(home)}_${FootballRepository.normName(away)}_${date.trim()}_${time.trim()}"
}

data class FixtureSnapshot(
    val fixtureId: Int,
    val homeName: String,
    val awayName: String,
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

    fun toJson(): JSONObject = JSONObject().apply {
        put("fixtureId", fixtureId)
        put("homeName", homeName)
        put("awayName", awayName)
        put("homeGoals", homeGoals ?: JSONObject.NULL)
        put("awayGoals", awayGoals ?: JSONObject.NULL)
        put("statusShort", statusShort)
        put("elapsed", elapsed ?: JSONObject.NULL)
        put("timestampMs", timestampMs ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject): FixtureSnapshot? {
            val id = o.optInt("fixtureId", -1)
            if (id <= 0) return null
            return FixtureSnapshot(
                fixtureId = id,
                homeName = o.optString("homeName", ""),
                awayName = o.optString("awayName", ""),
                homeGoals = if (o.isNull("homeGoals")) null else o.optInt("homeGoals"),
                awayGoals = if (o.isNull("awayGoals")) null else o.optInt("awayGoals"),
                statusShort = o.optString("statusShort", "NS"),
                elapsed = if (o.isNull("elapsed")) null else o.optInt("elapsed"),
                timestampMs = if (o.isNull("timestampMs")) null else o.optLong("timestampMs")
            )
        }
    }
}

data class GoalEvent(
    val minute: Int,
    val extra: Int?,
    val teamName: String,
    val playerName: String,
    val assistName: String?,
    val detail: String
) {
    fun formatMinute(): String = if (extra != null && extra > 0) "${minute}+${extra}'" else "${minute}'"

    fun formatLabel(): String {
        val tag = when {
            detail.equals("Own Goal", ignoreCase = true) -> " (GC)"
            detail.equals("Penalty", ignoreCase = true) -> " (P)"
            detail.equals("Missed Penalty", ignoreCase = true) -> " (Pênalti perdido)"
            else -> ""
        }
        val assist = assistName?.takeIf { it.isNotBlank() }?.let { " • assist. $it" }.orEmpty()
        val team = teamName.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "${formatMinute()}  ${playerName}$tag$team$assist"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("minute", minute)
        put("extra", extra ?: JSONObject.NULL)
        put("teamName", teamName)
        put("playerName", playerName)
        put("assistName", assistName ?: JSONObject.NULL)
        put("detail", detail)
    }

    companion object {
        fun fromJson(o: JSONObject): GoalEvent = GoalEvent(
            minute = o.optInt("minute", 0),
            extra = if (o.isNull("extra")) null else o.optInt("extra"),
            teamName = o.optString("teamName", ""),
            playerName = o.optString("playerName", "Gol"),
            assistName = if (o.isNull("assistName")) null else o.optString("assistName").ifBlank { null },
            detail = o.optString("detail", "")
        )
    }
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
    val timestampMs: Long?,
    val fixtureId: Int? = null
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
        o.put("fixtureId", fixtureId ?: JSONObject.NULL)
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

    private val tzBr = TimeZone.getTimeZone("GMT-03:00") // fixo: TVs antigas ainda aplicam horário de verão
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

    // Regex e nomes normalizados são reaproveitados: a comparação de jogos roda milhares de vezes
    private val accentsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val symbolsRegex = Regex("[^a-z0-9 ]")
    private val spacesRegex = Regex("\\s+")
    private val normCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val tokensCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    fun normName(s: String): String = normCache.getOrPut(s) {
        val noAccents = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(accentsRegex, "")
        noAccents.lowercase()
            .replace(symbolsRegex, " ")
            .trim()
            .replace(spacesRegex, " ")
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
                        ?: "CazéTV".takeIf { channels.any { normName(it) == "cazetv" } },
                    highlightsUrl = optText(obj, "highlightsUrl"),
                    score = optText(obj, "score")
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
                        youtubeBroadcaster = old.youtubeBroadcaster ?: match.youtubeBroadcaster,
                        highlightsUrl = old.highlightsUrl ?: match.highlightsUrl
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
        val flaMatches = allMatches.filter { isFlamengoMatch(it) && !isPastMatch(it) }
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
                if (month - 1 - now > 6) cal.add(Calendar.YEAR, -1)
            }
        }
        cal.set(Calendar.HOUR_OF_DAY, t.groupValues[1].toInt())
        cal.set(Calendar.MINUTE, t.groupValues[2].toIntOrNull() ?: 0)
        cal.set(Calendar.SECOND, 0)
        return cal.timeInMillis
    }

    /** Já começou ou começa em até [minutes]; sem horário conhecido, libera. */
    fun startsWithin(m: FootballMatch, minutes: Int): Boolean =
        kickoffMs(m)?.let { System.currentTimeMillis() >= it - minutes * 60_000L } ?: true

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

    private const val FIXTURES_CACHE_KEY = "fixtures_day_cache"
    private const val GOALS_CACHE_KEY = "fixture_goals_cache"
    private const val MAX_CACHED_GOAL_FIXTURES = 40
    private const val LIVE_GOALS_CACHE_TTL_MS = 2 * 60 * 1000L

    fun isYesterday(m: FootballMatch): Boolean =
        todayKeyBr(sortKey(m).coerceAtMost(4_000_000_000_000L)) == todayKeyBr(System.currentTimeMillis() - 86_400_000L)

    /** A cota da API-Football vira à meia-noite UTC e inclui o que o guia consumiu. */
    private fun quotaDay(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    fun quotaUsed(prefs: SharedPreferences): Int =
        if (prefs.getString("api_quota_day", "") == quotaDay()) prefs.getInt("api_quota_used", 0) else 0

    private fun recordQuota(prefs: SharedPreferences, conn: HttpURLConnection) {
        val remaining = conn.getHeaderField("x-ratelimit-requests-remaining")?.toIntOrNull()
        val used = if (remaining != null) 100 - remaining else quotaUsed(prefs) + 1
        prefs.edit().putString("api_quota_day", quotaDay()).putInt("api_quota_used", used).apply()
    }

    /** Teto para o que não é Flamengo: em dia de jogo, 70 consultas ficam reservadas. */
    fun otherQuotaLimit(prefs: SharedPreferences): Int {
        val fla = prefs.getString("flamengo_live_cache", null)?.let { parseFlamengoLiveJson(it) }
        val ts = fla?.timestampMs ?: return 90
        return if (!fla.isFinished && todayKeyBr(ts) == todayKeyBr()) 30 else 90
    }

    private fun teamTokens(name: String): Set<String> = tokensCache.getOrPut(name) {
        normName(name)
            .split(" ")
            .filter { it.length >= 3 && it !in ignoredTokens }
            .toSet()
    }

    fun teamsMatch(jsonTeam: String, apiTeam: String): Boolean {
        val a = normName(jsonTeam)
        val b = normName(apiTeam)
        if (a.isBlank() || b.isBlank()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        val ta = teamTokens(jsonTeam)
        val tb = teamTokens(apiTeam)
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.any { it in tb }
    }

    private val youthOrWomenTokens = setOf("u17", "u18", "u19", "u20", "u21", "u23", "sub", "women", "feminino", "reserves", "ii", "b")

    private fun isYouthOrWomen(name: String): Boolean {
        val tokens = normName(name).split(" ").filter { it.isNotBlank() }
        return tokens.any { it == "w" || it in youthOrWomenTokens }
    }

    /** Casa um jogo de jogos.json com o snapshot vindo de /fixtures?date=... (exige ambos os times). */
    fun findMatchingFixture(match: FootballMatch, fixtures: List<FixtureSnapshot>): FixtureSnapshot? {
        if (fixtures.isEmpty()) return null
        val matchKickoff = kickoffMs(match)
        val matchSpecial = isYouthOrWomen(match.home) || isYouthOrWomen(match.away)
        val candidates = fixtures.filter { f ->
            ((teamsMatch(match.home, f.homeName) && teamsMatch(match.away, f.awayName)) ||
                (teamsMatch(match.home, f.awayName) && teamsMatch(match.away, f.homeName)))
        }
        if (candidates.isEmpty()) return null
        val filtered = if (!matchSpecial) {
            candidates.filterNot { isYouthOrWomen(it.homeName) || isYouthOrWomen(it.awayName) }.ifEmpty { candidates }
        } else {
            candidates
        }
        if (matchKickoff == null) return filtered.first()
        val withCloseTime = filtered.filter { f ->
            f.timestampMs != null && kotlin.math.abs(f.timestampMs - matchKickoff) <= 4 * 60 * 60 * 1000L
        }
        val pool = withCloseTime.ifEmpty { filtered }
        return pool.minByOrNull { f ->
            f.timestampMs?.let { kotlin.math.abs(it - matchKickoff) } ?: Long.MAX_VALUE
        }
    }

    /** true se mandante/visitante vieram invertidos na API-Football em relação ao jogos.json. */
    fun isFixtureReversed(match: FootballMatch, fixture: FixtureSnapshot): Boolean =
        !(teamsMatch(match.home, fixture.homeName) && teamsMatch(match.away, fixture.awayName)) &&
            (teamsMatch(match.home, fixture.awayName) && teamsMatch(match.away, fixture.homeName))

    fun loadCachedFixtures(prefs: SharedPreferences): List<FixtureSnapshot> {
        val raw = prefs.getString(FIXTURES_CACHE_KEY, null) ?: return emptyList()
        return try {
            val arr = JSONObject(raw).optJSONArray("fixtures") ?: return emptyList()
            val out = mutableListOf<FixtureSnapshot>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                FixtureSnapshot.fromJson(obj)?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCachedFixtures(prefs: SharedPreferences, dayKey: String, fixtures: List<FixtureSnapshot>) {
        if (fixtures.isEmpty()) return
        try {
            val existing = loadCachedFixtures(prefs)
                .filter { f ->
                    val ts = f.timestampMs ?: return@filter false
                    val ageMs = System.currentTimeMillis() - ts
                    ageMs < 48 * 60 * 60 * 1000L
                }
                .associateBy { it.fixtureId }
                .toMutableMap()
            fixtures.forEach { existing[it.fixtureId] = it }
            val arr = JSONArray()
            existing.values.forEach { arr.put(it.toJson()) }
            val root = JSONObject().apply {
                put("dayKey", dayKey)
                put("fixtures", arr)
            }
            prefs.edit().putString(FIXTURES_CACHE_KEY, root.toString()).apply()
        } catch (_: Exception) {
            // ignora falha ao salvar cache
        }
    }

    /**
     * Busca gols/minutos sob demanda em /fixtures/events?fixture=ID&type=Goal.
     * Jogos encerrados ficam em cache local definitivo (0 requisições extras em cliques futuros).
     */
    fun fetchGoalEvents(
        prefs: SharedPreferences,
        apiFootballKey: String,
        fixtureId: Int,
        isFinished: Boolean,
        expectedGoals: Int
    ): List<GoalEvent>? {
        val now = System.currentTimeMillis()
        val cacheRoot = try {
            JSONObject(prefs.getString(GOALS_CACHE_KEY, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val cacheKey = fixtureId.toString()
        val cachedEntry = cacheRoot.optJSONObject(cacheKey)
        if (cachedEntry != null) {
            val cachedFinished = cachedEntry.optBoolean("finished", false)
            val fetchedAt = cachedEntry.optLong("fetchedAt", 0L)
            val freshEnough = cachedFinished || (now - fetchedAt < LIVE_GOALS_CACHE_TTL_MS)
            if (freshEnough && (cachedEntry.optJSONArray("goals")?.length() ?: 0) >= expectedGoals) {
                return parseCachedGoalList(cachedEntry.optJSONArray("goals"))
            }
        }

        if (apiFootballKey.isBlank() || apiFootballKey.startsWith("COLE_")) {
            return cachedEntry?.let { parseCachedGoalList(it.optJSONArray("goals")) }
        }
        if (quotaUsed(prefs) >= otherQuotaLimit(prefs)) {
            return cachedEntry?.let { parseCachedGoalList(it.optJSONArray("goals")) }
        }

        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("https://v3.football.api-sports.io/fixtures/events?fixture=$fixtureId&type=Goal").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("x-apisports-key", apiFootballKey)
            }
            conn = c
            val code = c.responseCode
            recordQuota(prefs, c)
            if (code !in 200..299) {
                return cachedEntry?.let { parseCachedGoalList(it.optJSONArray("goals")) }
            }
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            // A API devolve HTTP 200 também em erro de cota ou de chave
            val errors = root.opt("errors")
            if ((errors is JSONObject && errors.length() > 0) || (errors is JSONArray && errors.length() > 0)) {
                return cachedEntry?.let { parseCachedGoalList(it.optJSONArray("goals")) }
            }
            val resp = root.optJSONArray("response") ?: JSONArray()
            val goals = parseGoalEventsResponse(resp)

            val goalsArr = JSONArray()
            goals.forEach { goalsArr.put(it.toJson()) }
            val entry = JSONObject().apply {
                put("fetchedAt", now)
                put("finished", isFinished && goals.isNotEmpty())
                put("goals", goalsArr)
            }
            cacheRoot.put(cacheKey, entry)
            pruneGoalsCache(cacheRoot)
            prefs.edit().putString(GOALS_CACHE_KEY, cacheRoot.toString()).apply()
            goals
        } catch (_: Exception) {
            cachedEntry?.let { parseCachedGoalList(it.optJSONArray("goals")) }
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseGoalEventsResponse(resp: JSONArray): List<GoalEvent> {
        val out = mutableListOf<GoalEvent>()
        for (i in 0 until resp.length()) {
            val ev = resp.optJSONObject(i) ?: continue
            val detail = optText(ev, "detail").orEmpty()
            // Mantém apenas gols (ignora "Missed Penalty" se quiser ou mantém sinalizado)
            if (detail.equals("Missed Penalty", ignoreCase = true)) continue
            val time = ev.optJSONObject("time")
            val minute = time?.optInt("elapsed", 0) ?: 0
            val extra = if (time == null || time.isNull("extra")) null else time.optInt("extra")
            val teamName = ev.optJSONObject("team")?.let { optText(it, "name") }.orEmpty()
            val playerName = ev.optJSONObject("player")?.let { optText(it, "name") } ?: "Gol"
            val assistName = ev.optJSONObject("assist")?.let { optText(it, "name") }
            out.add(GoalEvent(minute, extra, teamName, playerName, assistName, detail))
        }
        return out.sortedWith(compareBy({ it.minute }, { it.extra ?: 0 }))
    }

    private fun parseCachedGoalList(arr: JSONArray?): List<GoalEvent> {
        if (arr == null) return emptyList()
        val out = mutableListOf<GoalEvent>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(GoalEvent.fromJson(it)) }
        }
        return out
    }

    private fun pruneGoalsCache(root: JSONObject) {
        val keys = root.keys().asSequence().toList()
        if (keys.size <= MAX_CACHED_GOAL_FIXTURES) return
        val oldestFirst = keys.sortedBy { root.optJSONObject(it)?.optLong("fetchedAt", 0L) ?: 0L }
        oldestFirst.take(keys.size - MAX_CACHED_GOAL_FIXTURES).forEach { root.remove(it) }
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
            timestampMs = if (o.isNull("timestampMs")) null else o.optLong("timestampMs"),
            fixtureId = if (o.isNull("fixtureId")) null else o.optInt("fixtureId")
        )
    } catch (_: Exception) {
        null
    }

    fun fetchFlamengoFromApi(
        prefs: SharedPreferences,
        apiFootballKey: String,
        dayKey: String,
        nowMs: Long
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
            prefs.edit().putLong("flamengo_api_last_fetch", nowMs).apply()
            recordQuota(prefs, c)

            if (code !in 200..299) return null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val resp = JSONObject(body).optJSONArray("response") ?: return null

            // Reaproveita a mesma resposta para salvar placares e fixtureIds dos outros jogos do dia (0 custo extra).
            val snapshots = mutableListOf<FixtureSnapshot>()
            var flaFixtureObj: JSONObject? = null
            for (i in 0 until resp.length()) {
                val f = resp.optJSONObject(i) ?: continue
                val fix = f.optJSONObject("fixture") ?: continue
                val statusObj = fix.optJSONObject("status") ?: continue
                val teamsObj = f.optJSONObject("teams") ?: continue
                val homeObj = teamsObj.optJSONObject("home") ?: continue
                val awayObj = teamsObj.optJSONObject("away") ?: continue
                val goalsObj = f.optJSONObject("goals")
                val fixtureId = fix.optInt("id", -1)
                if (fixtureId > 0) {
                    snapshots.add(
                        FixtureSnapshot(
                            fixtureId = fixtureId,
                            homeName = homeObj.optString("name", ""),
                            awayName = awayObj.optString("name", ""),
                            homeGoals = if (goalsObj == null || goalsObj.isNull("home")) null else goalsObj.optInt("home"),
                            awayGoals = if (goalsObj == null || goalsObj.isNull("away")) null else goalsObj.optInt("away"),
                            statusShort = statusObj.optString("short", "NS"),
                            elapsed = if (statusObj.isNull("elapsed")) null else statusObj.optInt("elapsed"),
                            timestampMs = parseIsoToMillis(fix.optString("date", ""))
                        )
                    )
                }
                if (flaFixtureObj == null &&
                    (homeObj.optInt("id") == FLAMENGO_TEAM_ID || awayObj.optInt("id") == FLAMENGO_TEAM_ID)
                ) {
                    flaFixtureObj = f
                }
            }
            saveCachedFixtures(prefs, dayKey, snapshots)

            val fixtureObj = flaFixtureObj ?: return null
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
                timestampMs = parseIsoToMillis(fixture.optString("date", "")),
                fixtureId = fixture.optInt("id", -1).takeIf { it > 0 }
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun presetLogoFor(teamName: String): String? {
        val n = normName(teamName)
        // Nome exato: "Grêmio Novorizontino" não pode receber o escudo do Grêmio
        return presetClubLogos[n] ?: presetClubLogos[n.removeSuffix(" da gama")]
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
            if (quotaUsed(prefs) < minOf(75, otherQuotaLimit(prefs))) {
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
                    recordQuota(prefs, c)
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
