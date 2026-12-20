package com.joao.bravialauncher

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity() {

    private var dockContainer: LinearLayout? = null
    private var contentContainer: LinearLayout? = null
    private var sectionTitle: TextView? = null
    private var weatherText: TextView? = null
    private var topBar: LinearLayout? = null
    private var utilitiesBar: LinearLayout? = null

    private var btnDiscover: Button? = null
    private var btnTrending: Button? = null
    private var btnFootball: Button? = null

    private var bgLayer: FrameLayout? = null
    private var bgBlurView: ImageView? = null
    private var bgOverlayView: View? = null

    private var flamengoCard: LinearLayout? = null
    private var flamengoHomeLogo: ImageView? = null
    private var flamengoAwayLogo: ImageView? = null
    private var flamengoScoreText: TextView? = null
    private var flamengoMetaText: TextView? = null

    private var activeTab = "trending"
    private var discoverPage = 1
    private val discoverItems = mutableListOf<MediaItem>()
    private var trendingPage = 1
    private val trendingItems = mutableListOf<MediaItem>()
    private var isLoadingMedia = false

    private val footballMatches = mutableListOf<FootballMatch>()
    private var flamengoPollingJob: Job? = null
    private var currentFlamengoLive: FlamengoLiveState? = null

    private val prefs by lazy { getSharedPreferences("bravia_launcher_prefs", Context.MODE_PRIVATE) }
    private val recentPackages = mutableListOf<String>()
    private val posterCache = ConcurrentHashMap<String, Bitmap>()
    private val logoCache = ConcurrentHashMap<String, Bitmap>()
    private val providerCache = ConcurrentHashMap<String, String>()

    private val defaultPinnedPackages = listOf(
        "com.globo.globotv",
        "com.disney.disneyplus",
        "com.claro.tvmais",
        "com.google.android.youtube.tv"
    )

    private val matchesUrl =
        "https://raw.githubusercontent.com/juniormarcelogomes-crypto/guia-de-transmissoes/main/jogos.json"
    private val apiFootballKey = "f2b903ac8f268bb8e1ff379b54b271d6"
    private val flamengoTeamId = 127

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dockContainer = findViewById(resources.getIdentifier("dockContainer", "id", packageName))
        contentContainer = findViewById(resources.getIdentifier("contentContainer", "id", packageName))
        sectionTitle = findViewById(resources.getIdentifier("sectionTitle", "id", packageName))
        weatherText = findViewById(resources.getIdentifier("weatherText", "id", packageName))
        topBar = findViewById(resources.getIdentifier("topBar", "id", packageName))

        setupBlurredBackground()
        loadRecentPackages()
        setupTopFilters()
        setupTopUtilityBar()
        setupFlamengoCard()
        rebuildDock()
        loadWeather()
        loadFootballMatches(openList = false)
        refreshFlamengoApiNow()
        startFlamengoSmartPolling()
        loadTrending(reset = true)
    }

    override fun onResume() {
        super.onResume()
        loadFootballMatches(openList = activeTab == "football")
        refreshFlamengoApiNow()
        startFlamengoSmartPolling()
    }

    override fun onPause() {
        super.onPause()
        flamengoPollingJob?.cancel()
    }

    private fun setupBlurredBackground() {
        val contentRoot = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (bgLayer != null) return

        val img = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.45f
            isClickable = false
            isFocusable = false
        }

        val overlay = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#55090D16"),
                    Color.parseColor("#6E090D16"),
                    Color.parseColor("#CC090D16")
                )
            )
            isClickable = false
            isFocusable = false
        }

        val layer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
            addView(img)
            addView(overlay)
        }

        bgBlurView = img
        bgOverlayView = overlay
        bgLayer = layer
        contentRoot.addView(layer, 0)
    }

    private fun updateBlurredBackground(posterUrl: String) {
        val view = bgBlurView ?: return
        val bmp = posterCache[posterUrl] ?: return
        val scaled = Bitmap.createScaledBitmap(bmp, 640, 360, true)
        view.setImageBitmap(scaled)
    }

    private fun setupTopFilters() {
        val discoverId = resources.getIdentifier("btnDiscover", "id", packageName)
        val trendingId = resources.getIdentifier("btnTrending", "id", packageName)
        val footballId = resources.getIdentifier("btnFootball", "id", packageName)

        btnDiscover = if (discoverId != 0) findViewById(discoverId) else null
        btnTrending = if (trendingId != 0) findViewById(trendingId) else null
        btnFootball = if (footballId != 0) findViewById(footballId) else null

        if (btnFootball == null) {
            val parent = topBar
            val anchor = btnDiscover ?: btnTrending
            if (parent != null) {
                val created = Button(this).apply {
                    text = "FUTEBOL"
                    isAllCaps = true
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = 0
                    typeface = anchor?.typeface
                    setPadding(
                        anchor?.paddingLeft ?: dp(14),
                        anchor?.paddingTop ?: dp(6),
                        anchor?.paddingRight ?: dp(14),
                        anchor?.paddingBottom ?: dp(6)
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        anchor?.layoutParams?.height ?: LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(6)
                    }
                }
                val idx = if (anchor != null) (parent.indexOfChild(anchor) + 1).coerceAtMost(parent.childCount) else parent.childCount
                parent.addView(created, idx)
                btnFootball = created
            }
        }

        fun applyPillStyle(btn: Button?, active: Boolean, focused: Boolean) {
            btn ?: return
            btn.isFocusable = true
            btn.isFocusableInTouchMode = true
            btn.isAllCaps = true
            btn.textSize = 11f
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(
                    Color.parseColor(
                        when {
                            focused -> "#0F2942"
                            active -> "#1E293B"
                            else -> "#111827"
                        }
                    )
                )
                setStroke(
                    dp(if (focused || active) 3 else 1),
                    Color.parseColor(if (focused || active) "#38BDF8" else "#44FFFFFF")
                )
            }
            btn.setTextColor(Color.parseColor(if (focused || active) "#FFFFFF" else "#CBD5E1"))
            val scale = if (focused) 1.05f else 1.0f
            btn.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
        }

        fun refreshTabs() {
            applyPillStyle(btnDiscover, activeTab == "discover", btnDiscover?.isFocused == true)
            applyPillStyle(btnTrending, activeTab == "trending", btnTrending?.isFocused == true)
            applyPillStyle(btnFootball, activeTab == "football", btnFootball?.isFocused == true)
        }

        btnDiscover?.setOnFocusChangeListener { _, _ -> refreshTabs() }
        btnTrending?.setOnFocusChangeListener { _, _ -> refreshTabs() }
        btnFootball?.setOnFocusChangeListener { _, _ -> refreshTabs() }

        btnDiscover?.setOnClickListener {
            activeTab = "discover"
            refreshTabs()
            loadDiscover(reset = true)
        }
        btnTrending?.setOnClickListener {
            activeTab = "trending"
            refreshTabs()
            loadTrending(reset = true)
        }
        btnFootball?.setOnClickListener {
            activeTab = "football"
            refreshTabs()
            loadFootballMatches(openList = true)
        }

        refreshTabs()
    }

    private fun setupFlamengoCard() {
        val anchor = sectionTitle ?: return
        val parent = anchor.parent as? ViewGroup ?: return
        if (flamengoCard != null) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#D91A0B12"))
                setStroke(dp(1), Color.parseColor("#99EF4444"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
            visibility = View.VISIBLE
        }

        val homeLogo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val awayLogo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        val scoreTv = TextView(this).apply {
            text = "Flamengo"
            textSize = 11f
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        val metaTv = TextView(this).apply {
            text = "Buscando na API-Football..."
            textSize = 9f
            setTextColor(Color.parseColor("#FCA5A5"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(scoreTv)
        textCol.addView(metaTv)

        card.addView(homeLogo)
        card.addView(textCol)
        card.addView(awayLogo)

        val idx = parent.indexOfChild(anchor)
        parent.addView(card, (idx + 1).coerceAtMost(parent.childCount))

        flamengoCard = card
        flamengoHomeLogo = homeLogo
        flamengoAwayLogo = awayLogo
        flamengoScoreText = scoreTv
        flamengoMetaText = metaTv

        val cachedLiveJson = prefs.getString("flamengo_live_cache", null)
        if (!cachedLiveJson.isNullOrBlank()) {
            runCatching {
                currentFlamengoLive = parseFlamengoLiveJson(cachedLiveJson)
            }
        }
        renderFlamengoCard()
    }

    private fun refreshFlamengoApiNow() {
        lifecycleScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
            val savedDay = prefs.getString("flamengo_api_day", "")
            val countToday = if (savedDay == dayKey) prefs.getInt("flamengo_api_count", 0) else 0
            val lastFetch = prefs.getLong("flamengo_api_last_fetch", 0L)
            if (countToday < 95 && (now - lastFetch) >= 5 * 60 * 1000L) {
                fetchFlamengoFromApi(dayKey, countToday, now)
            }
        }
    }

    private fun loadFootballMatches(openList: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val raw = URL(matchesUrl).readText()
                prefs.edit().putString("cached_jogos_json", raw).apply()
                parseAndShowFootball(raw, openList)
            } catch (_: Exception) {
                val cached = prefs.getString("cached_jogos_json", null)
                if (!cached.isNullOrBlank()) {
                    parseAndShowFootball(cached, openList)
                } else if (openList) {
                    withContext(Dispatchers.Main) {
                        sectionTitle?.text = "FUTEBOL"
                        contentContainer?.removeAllViews()
                        addInfoCard("Sem conexão para carregar jogos.json.")
                    }
                }
            }
        }
    }

    private suspend fun parseAndShowFootball(rawJson: String, openList: Boolean) {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("matches")
        val list = mutableListOf<FootballMatch>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val chArr = obj.optJSONArray("channels")
                val channels = mutableListOf<String>()
                if (chArr != null) {
                    for (j in 0 until chArr.length()) {
                        channels.add(chArr.optString(j))
                    }
                }
                list.add(
                    FootballMatch(
                        league = obj.optString("league"),
                        flag = obj.optString("flag"),
                        date = obj.optString("date"),
                        time = obj.optString("time"),
                        home = obj.optString("home"),
                        away = obj.optString("away"),
                        channels = channels,
                        homeLogo = obj.optString("home_logo").ifBlank { obj.optString("homeLogo") },
                        awayLogo = obj.optString("away_logo").ifBlank { obj.optString("awayLogo") }
                    )
                )
            }
        }

        withContext(Dispatchers.Main) {
            footballMatches.clear()
            footballMatches.addAll(list)
            if (openList && activeTab == "football") {
                renderFootballList()
            }
        }
    }

    private fun startFlamengoSmartPolling() {
        flamengoPollingJob?.cancel()
        flamengoPollingJob = lifecycleScope.launch(Dispatchers.IO) {
            while (isActive) {
                val now = System.currentTimeMillis()
                val lastFetch = prefs.getLong("flamengo_api_last_fetch", 0L)
                val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val savedDay = prefs.getString("flamengo_api_day", "")
                val countToday = if (savedDay == dayKey) prefs.getInt("flamengo_api_count", 0) else 0

                val live = currentFlamengoLive
                val isLiveMatch = live?.isLive == true
                val isNearMatch = live?.timestampMs?.let { kotlin.math.abs(it - now) <= 3 * 60 * 60 * 1000L } == true
                val minIntervalMs = when {
                    isLiveMatch -> 3 * 60 * 1000L
                    isNearMatch -> 30 * 60 * 1000L
                    else -> 12 * 60 * 60 * 1000L
                }

                val shouldFetch = (now - lastFetch) >= minIntervalMs && countToday < 95
                if (shouldFetch) {
                    fetchFlamengoFromApi(dayKey, countToday, now)
                }

                delay(60_000L)
            }
        }
    }

    private suspend fun fetchFlamengoFromApi(dayKey: String, currentCount: Int, nowMs: Long) {
        try {
            val url = URL("https://v3.football.api-sports.io/fixtures?team=$flamengoTeamId&next=1")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 7000
                requestMethod = "GET"
                setRequestProperty("x-apisports-key", apiFootballKey)
            }
            val code = conn.responseCode
            prefs.edit()
                .putLong("flamengo_api_last_fetch", nowMs)
                .putString("flamengo_api_day", dayKey)
                .putInt("flamengo_api_count", currentCount + 1)
                .apply()

            if (code !in 200..299) {
                conn.disconnect()
                return
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val root = JSONObject(body)
            val resp = root.optJSONArray("response") ?: return
            if (resp.length() == 0) return

            val fixtureObj = resp.getJSONObject(0)
            val fixture = fixtureObj.getJSONObject("fixture")
            val status = fixture.getJSONObject("status")
            val shortStatus = status.optString("short", "NS")
            val elapsed = if (status.isNull("elapsed")) null else status.optInt("elapsed")
            val isoDate = fixture.optString("date", "")
            val timestampMs = parseIsoToMillis(isoDate)

            val teams = fixtureObj.getJSONObject("teams")
            val home = teams.getJSONObject("home")
            val away = teams.getJSONObject("away")
            val goals = fixtureObj.getJSONObject("goals")

            val state = FlamengoLiveState(
                homeName = home.optString("name", "Flamengo"),
                awayName = away.optString("name", "Adversário"),
                homeLogo = home.optString("logo", ""),
                awayLogo = away.optString("logo", ""),
                homeGoals = if (goals.isNull("home")) null else goals.optInt("home"),
                awayGoals = if (goals.isNull("away")) null else goals.optInt("away"),
                statusShort = shortStatus,
                elapsed = elapsed,
                timestampMs = timestampMs
            )

            currentFlamengoLive = state
            prefs.edit().putString("flamengo_live_cache", state.toJson()).apply()
            withContext(Dispatchers.Main) {
                renderFlamengoCard()
            }
        } catch (_: Exception) {
        }
    }

    private fun renderFlamengoCard() {
        val card = flamengoCard ?: return
        val cachedFallback = prefs.getString("flamengo_live_cache", null)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { parseFlamengoLiveJson(it) }.getOrNull() }
        val live = currentFlamengoLive ?: cachedFallback

        card.visibility = View.VISIBLE
        if (live == null) {
            flamengoScoreText?.text = "Flamengo"
            flamengoMetaText?.text = "API-Football"
            flamengoHomeLogo?.visibility = View.GONE
            flamengoAwayLogo?.visibility = View.GONE
            return
        }

        val scoreOrVs = if ((live.isLive || live.isFinished) && live.homeGoals != null && live.awayGoals != null) {
            "${live.homeName} ${live.homeGoals} x ${live.awayGoals} ${live.awayName}"
        } else {
            "${live.homeName} vs ${live.awayName}"
        }

        val timeOrStatus = when {
            live.isLive -> "AO VIVO ${live.elapsed?.let { "${it}'" } ?: live.statusShort}"
            live.isFinished -> "ENCERRADO"
            live.timestampMs != null -> formatMillisBrasilia(live.timestampMs)
            else -> "Agendado"
        }

        val channelHint = footballMatches.firstOrNull {
            it.home.contains("Flamengo", true) || it.away.contains("Flamengo", true)
        }?.channels?.firstOrNull()

        flamengoScoreText?.text = scoreOrVs
        flamengoMetaText?.text = listOfNotNull(timeOrStatus, channelHint).joinToString(" • ")

        loadLogoInto(live.homeLogo, flamengoHomeLogo)
        loadLogoInto(live.awayLogo, flamengoAwayLogo)
    }

    private fun createChannelBadge(channel: String): TextView {
        val lower = channel.lowercase()
        val (bgHex, fgHex, shortLabel) = when {
            "globo" in lower -> Triple("#065F46", "#ECFDF5", "GLOBO")
            "sportv" in lower -> Triple("#1E3A8A", "#DBEAFE", "SPORTV")
            "premiere" in lower -> Triple("#14532D", "#DCFCE7", "PREMIERE")
            "cazé" in lower || "caze" in lower -> Triple("#78350F", "#FEF3C7", "CAZÉTV")
            "disney" in lower -> Triple("#1D4ED8", "#EFF6FF", "DISNEY+")
            "espn" in lower -> Triple("#991B1B", "#FEE2E2", "ESPN")
            "youtube" in lower -> Triple("#7F1D1D", "#FEE2E2", "YT")
            else -> Triple("#1E293B", "#E2E8F0", channel.take(12).uppercase())
        }
        return TextView(this).apply {
            text = shortLabel
            textSize = 8.5f
            setTextColor(Color.parseColor(fgHex))
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = dp(4)
                topMargin = dp(5)
            }
        }
    }

    private fun renderFootballList() {
        val container = contentContainer ?: return
        activeTab = "football"
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "FUTEBOL"
        container.removeAllViews()

        if (footballMatches.isEmpty()) {
            addInfoCard("Nenhum jogo encontrado em jogos.json.")
            return
        }

        footballMatches.forEach { match ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(10)
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isFocusable = true
                isFocusableInTouchMode = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#CC131C2B"))
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                }
                setOnFocusChangeListener { v, hasFocus ->
                    val s = if (hasFocus) 1.04f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(110).start()
                }
            }

            val teamsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val homeLogo = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val awayLogo = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            val centerTv = TextView(this).apply {
                text = match.time
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            loadLogoInto(match.homeLogo, homeLogo)
            loadLogoInto(match.awayLogo, awayLogo)

            teamsRow.addView(homeLogo)
            teamsRow.addView(centerTv)
            teamsRow.addView(awayLogo)
            card.addView(teamsRow)

            card.addView(TextView(this).apply {
                text = "${match.home} x ${match.away}"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            })

            card.addView(TextView(this).apply {
                text = "${match.flag} ${match.league} • ${match.date}"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 10f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })

            val badgesRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            match.channels.take(3).forEach { ch ->
                badgesRow.addView(createChannelBadge(ch))
            }
            card.addView(badgesRow)

            container.addView(card)
        }
    }

    private fun loadLogoInto(url: String, target: ImageView?) {
        val view = target ?: return
        if (url.isBlank()) {
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        val cached = logoCache[url]
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val bmp = URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    logoCache[url] = bmp
                    withContext(Dispatchers.Main) { view.setImageBitmap(bmp) }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun parseIsoToMillis(iso: String): Long? {
        if (iso.isBlank()) return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (p in patterns) {
            try {
                val sdf = SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                return sdf.parse(iso)?.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun formatMillisBrasilia(ms: Long): String {
        val sdf = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).apply {
            timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
        }
        return sdf.format(Date(ms))
    }

    private fun setupTopUtilityBar() {
        val barParent = topBar ?: return
        utilitiesBar?.let { (it.parent as? ViewGroup)?.removeView(it) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#CC0F172A"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(10)
            }
        }

        val actions = listOf(
            "recent" to "Recentes",
            "ram" to "Limpar RAM",
            "wifi" to "Wi-Fi",
            "config" to "Config",
            "hdmi" to "HDMI"
        )

        actions.forEachIndexed { idx, (kind, label) ->
            val isHdmi = kind == "hdmi"
            val item = FrameLayout(this).apply {
                contentDescription = label
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = LinearLayout.LayoutParams(
                    if (isHdmi) dp(42) else dp(28),
                    dp(26)
                ).apply {
                    if (idx < actions.lastIndex) marginEnd = dp(3)
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.TRANSPARENT)
                }
            }

            val iconView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setImageDrawable(makeUtilityIcon(kind))
            }
            item.addView(iconView)

            item.setOnFocusChangeListener { v, hasFocus ->
                v.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (hasFocus) Color.parseColor("#3338BDF8") else Color.TRANSPARENT)
                    if (hasFocus) setStroke(dp(2), Color.parseColor("#38BDF8"))
                }
            }
            item.setOnClickListener {
                when (kind) {
                    "recent" -> showRecentApps()
                    "ram" -> {
                        Toast.makeText(this@MainActivity, "RAM aliviada", Toast.LENGTH_SHORT).show()
                        rebuildDock()
                    }
                    "wifi" -> startActivitySafe(Intent(Settings.ACTION_WIFI_SETTINGS))
                    "config" -> startActivitySafe(Intent(Settings.ACTION_SETTINGS))
                    "hdmi" -> showHdmiMenu()
                }
            }
            bar.addView(item)
        }

        val clockBoxId = resources.getIdentifier("clockBox", "id", packageName)
        val clockIndex = if (clockBoxId != 0) {
            val clockView = barParent.findViewById<View?>(clockBoxId)
            if (clockView != null) barParent.indexOfChild(clockView) else barParent.childCount
        } else {
            barParent.childCount
        }

        utilitiesBar = bar
        barParent.addView(bar, clockIndex)
    }

    private fun makeUtilityIcon(kind: String): Drawable {
        val w = if (kind == "hdmi") dp(42) else dp(28)
        val h = dp(26)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat().coerceAtLeast(1.8f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        when (kind) {
            "recent" -> {
                val r = dp(6).toFloat()
                canvas.drawCircle(w / 2f, h / 2f, r, paint)
                canvas.drawLine(w / 2f, h / 2f, w / 2f, h / 2f - r * 0.55f, paint)
                canvas.drawLine(w / 2f, h / 2f, w / 2f + r * 0.45f, h / 2f, paint)
            }
            "ram" -> {
                val rect = RectF(w / 2f - dp(6), h / 2f - dp(6), w / 2f + dp(6), h / 2f + dp(6))
                canvas.drawRoundRect(rect, dp(2).toFloat(), dp(2).toFloat(), paint)
                canvas.drawLine(w / 2f - dp(3), h / 2f, w / 2f + dp(3), h / 2f, paint)
            }
            "wifi" -> {
                val cx = w / 2f
                val cy = h / 2f + dp(4)
                canvas.drawArc(RectF(cx - dp(8), cy - dp(11), cx + dp(8), cy + dp(5)), 215f, 110f, false, paint)
                canvas.drawArc(RectF(cx - dp(5), cy - dp(7), cx + dp(5), cy + dp(3)), 215f, 110f, false, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, dp(1).toFloat().coerceAtLeast(1.8f), paint)
            }
            "config" -> {
                canvas.drawCircle(w / 2f, h / 2f, dp(5).toFloat(), paint)
                canvas.drawCircle(w / 2f, h / 2f, dp(2).toFloat(), paint)
            }
            "hdmi" -> {
                val rect = RectF(dp(5).toFloat(), dp(6).toFloat(), (w - dp(5)).toFloat(), (h - dp(6)).toFloat())
                canvas.drawRoundRect(rect, dp(3).toFloat(), dp(3).toFloat(), paint)
                paint.style = Paint.Style.FILL
                paint.textSize = dp(7).toFloat()
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("HDMI", w / 2f, h / 2f + dp(2), paint)
            }
        }
        return BitmapDrawable(resources, bmp)
    }

    private fun loadRecentPackages() {
        val saved = prefs.getString("recent_apps", null).orEmpty()
        recentPackages.clear()
        if (saved.isNotBlank()) {
            recentPackages.addAll(saved.split(",").map { it.trim() }.filter { it.isNotEmpty() })
        }
    }

    private fun saveRecentPackages() {
        prefs.edit().putString("recent_apps", recentPackages.distinct().take(12).joinToString(",")).apply()
    }

    private fun getPinnedPackages(): MutableList<String> {
        val saved = prefs.getString("pinned_apps", null)
        if (saved == null) {
            val resolved = resolveInitialPinned()
            savePinnedPackages(resolved)
            return resolved.toMutableList()
        }
        return saved.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    }

    private fun resolveInitialPinned(): List<String> {
        val installed = getLaunchableApps().map { it.activityInfo.packageName }.toSet()
        val matched = defaultPinnedPackages.filter { installed.contains(it) }.toMutableList()
        if (matched.isEmpty()) {
            getLaunchableApps()
                .map { it.activityInfo.packageName }
                .filterNot { it.contains("sony", true) || it.contains("settings", true) }
                .take(4)
                .forEach { matched.add(it) }
        }
        return matched
    }

    private fun savePinnedPackages(packages: List<String>) {
        prefs.edit().putString("pinned_apps", packages.distinct().joinToString(",")).apply()
    }

    private fun rebuildDock() {
        val container = dockContainer ?: return
        container.removeAllViews()
        val pm = packageManager

        val pinned = getPinnedPackages()
        val launchableMap = getLaunchableApps().associateBy { it.activityInfo.packageName }

        pinned.forEach { pkg ->
            val resolveInfo = launchableMap[pkg] ?: return@forEach
            val label = resolveInfo.loadLabel(pm).toString()
            val bannerOrIcon = try {
                resolveInfo.activityInfo.loadBanner(pm)
                    ?: resolveInfo.activityInfo.applicationInfo.loadBanner(pm)
                    ?: resolveInfo.loadIcon(pm)
            } catch (_: Exception) {
                resolveInfo.loadIcon(pm)
            }

            container.addView(
                createAppTile(
                    label = label,
                    drawable = bannerOrIcon,
                    glyph = null,
                    widthDp = 118,
                    heightDp = 68,
                    onClick = { launchPackage(pkg) },
                    onLongClick = {
                        AlertDialog.Builder(this)
                            .setTitle(label)
                            .setItems(arrayOf("Remover da tela inicial")) { _, _ ->
                                val updated = getPinnedPackages().apply { remove(pkg) }
                                savePinnedPackages(updated)
                                rebuildDock()
                            }
                            .show()
                        true
                    }
                )
            )
        }

        container.addView(
            createAppTile(
                label = "Adicionar",
                drawable = null,
                glyph = "+",
                widthDp = 84,
                heightDp = 68,
                onClick = { showAddAppDialog() },
                onLongClick = null
            )
        )

        container.addView(
            createAppTile(
                label = "Todos os apps",
                drawable = null,
                glyph = "≡",
                widthDp = 102,
                heightDp = 68,
                onClick = { showAllAppsDialog() },
                onLongClick = null
            )
        )
    }

    private fun createAppTile(
        label: String,
        drawable: Drawable?,
        glyph: String?,
        widthDp: Int,
        heightDp: Int,
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)?
    ): FrameLayout {
        val radiusPx = dp(14).toFloat()
        val tile = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp)).apply {
                rightMargin = dp(8)
            }
            isFocusable = true
            isFocusableInTouchMode = true
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            background = GradientDrawable().apply {
                cornerRadius = radiusPx
                setColor(Color.parseColor("#131A26"))
            }
            foreground = makeBorderDrawable(focused = false, radiusPx = radiusPx)
        }

        if (drawable != null) {
            val w = drawable.intrinsicWidth
            val h = drawable.intrinsicHeight
            val isWideBanner = w > 0 && h > 0 && w > h
            val img = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    if (!isWideBanner) {
                        val pad = dp(8)
                        setMargins(pad, pad, pad, dp(18))
                    }
                }
                scaleType = if (isWideBanner) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                setImageDrawable(drawable)
            }
            tile.addView(img)

            tile.addView(
                TextView(this).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 9.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(2), dp(6), dp(2))
                    setBackgroundColor(Color.parseColor("#B8090D16"))
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM
                    )
                }
            )
        } else {
            tile.addView(
                TextView(this).apply {
                    text = glyph ?: ""
                    setTextColor(Color.WHITE)
                    textSize = 22f
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ).apply {
                        bottomMargin = dp(10)
                    }
                }
            )
            tile.addView(
                TextView(this).apply {
                    text = label
                    setTextColor(Color.parseColor("#CBD5E1"))
                    textSize = 9.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(1), dp(4), dp(3))
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM
                    )
                }
            )
        }

        tile.setOnFocusChangeListener { v, hasFocus ->
            (v as FrameLayout).foreground = makeBorderDrawable(focused = hasFocus, radiusPx = radiusPx)
            val s = if (hasFocus) 1.05f else 1.0f
            v.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }
        tile.setOnClickListener { onClick() }
        if (onLongClick != null) tile.setOnLongClickListener { onLongClick() }
        return tile
    }

    private fun makeBorderDrawable(focused: Boolean, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.TRANSPARENT)
            setStroke(
                if (focused) dp(3) else dp(1),
                if (focused) Color.parseColor("#38BDF8") else Color.parseColor("#33FFFFFF")
            )
        }
    }

    private fun showHdmiMenu() {
        val options = arrayOf("HDMI 1", "HDMI 2", "HDMI 3")
        AlertDialog.Builder(this)
            .setTitle("Entradas HDMI")
            .setItems(options) { _, which -> openHdmiInput(which + 1) }
            .show()
    }

    private fun showAddAppDialog() {
        val pm = packageManager
        val apps = getLaunchableApps()
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
        val labels = apps.map { it.loadLabel(pm).toString() }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Adicionar à tela inicial")
            .setItems(labels) { _, which ->
                val pkg = apps[which].activityInfo.packageName
                val updated = getPinnedPackages().apply {
                    remove(pkg)
                    add(pkg)
                }
                savePinnedPackages(updated)
                rebuildDock()
            }
            .show()
    }

    private fun showAllAppsDialog() {
        val pm = packageManager
        val apps = getLaunchableApps()
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
        val labels = apps.map { it.loadLabel(pm).toString() }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Todos os aplicativos")
            .setItems(labels) { _, which -> launchPackage(apps[which].activityInfo.packageName) }
            .show()
    }

    private fun getLaunchableApps() =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) },
            0
        ).ifEmpty {
            packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
                0
            )
        }

    private fun launchPackage(pkg: String) {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            recentPackages.remove(pkg)
            recentPackages.add(0, pkg)
            saveRecentPackages()
            startActivitySafe(intent)
        } else {
            Toast.makeText(this, "Não foi possível abrir o app.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openHdmiInput(port: Int) {
        val candidates = listOf(
            Intent("com.sony.dtv.intent.action.HDMI_$port"),
            Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("content://android.media.tv/passthrough/com.sony.dtv.sc.inputservice/.TvInputService/HW$port")
            }
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(this, "Use o botão Input do controle para HDMI $port", Toast.LENGTH_SHORT).show()
    }

    private fun showRecentApps() {
        loadRecentPackages()
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "RECENTES"
        contentContainer?.removeAllViews()

        val installedPkgs = getLaunchableApps().map { it.activityInfo.packageName }.toSet()
        val validRecents = recentPackages.filter { installedPkgs.contains(it) }

        if (validRecents.isEmpty()) {
            addInfoCard("Nenhum app recente registrado ainda. Abra um app pelo launcher para aparecer aqui.")
            return
        }

        val pm = packageManager
        validRecents.forEach { pkg ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            addTextCard(label, "Abrir aplicativo") { launchPackage(pkg) }
        }
    }

    private fun loadTrending(reset: Boolean = true) {
        if (isLoadingMedia) return
        activeTab = "trending"
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "EM ALTA (PT-BR)"
        val focusIndex = if (reset) null else (trendingItems.size - 1).coerceAtLeast(0)
        if (reset) {
            trendingPage = 1
            trendingItems.clear()
        }
        isLoadingMedia = true
        lifecycleScope.launch {
            var errorMsg: String? = null
            try {
                val fetched = TmdbClient.fetchTrending(trendingPage)
                val existingIds = trendingItems.map { it.id }.toSet()
                val added = fetched.filter { it.id !in existingIds }
                trendingItems.addAll(added)
                if (!reset && added.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Sem mais títulos novos em Em alta", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                errorMsg = "Erro TMDB: ${e.javaClass.simpleName}: ${e.message ?: "sem detalhes"}"
            } finally {
                isLoadingMedia = false
                if (trendingItems.isEmpty() && errorMsg != null) {
                    contentContainer?.removeAllViews()
                    addInfoCard(errorMsg)
                } else {
                    renderMediaList(
                        items = trendingItems,
                        showLoadMore = trendingItems.isNotEmpty(),
                        isDiscover = false,
                        focusIndex = focusIndex
                    )
                }
            }
        }
    }

    private fun loadDiscover(reset: Boolean = false) {
        if (isLoadingMedia) return
        activeTab = "discover"
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "DESCUBRA"
        val focusIndex = if (reset) null else (discoverItems.size - 1).coerceAtLeast(0)
        if (reset) {
            discoverPage = 1
            discoverItems.clear()
        }
        isLoadingMedia = true
        lifecycleScope.launch {
            var errorMsg: String? = null
            try {
                val fetched = TmdbClient.fetchDiscover(discoverPage)
                val existingIds = discoverItems.map { it.id }.toSet()
                val added = fetched.filter { it.id !in existingIds }
                discoverItems.addAll(added)
                if (!reset && added.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Sem mais títulos novos em Descubra", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                errorMsg = "Erro TMDB: ${e.javaClass.simpleName}: ${e.message ?: "sem detalhes"}"
            } finally {
                isLoadingMedia = false
                if (discoverItems.isEmpty() && errorMsg != null) {
                    contentContainer?.removeAllViews()
                    addInfoCard(errorMsg)
                } else {
                    renderMediaList(
                        items = discoverItems,
                        showLoadMore = discoverItems.isNotEmpty(),
                        isDiscover = true,
                        focusIndex = focusIndex
                    )
                }
            }
        }
    }

    private fun renderMediaList(
        items: List<MediaItem>,
        showLoadMore: Boolean = false,
        isDiscover: Boolean = true,
        focusIndex: Int? = null
    ) {
        val container = contentContainer ?: return
        container.removeAllViews()
        if (items.isEmpty()) {
            addInfoCard("Sem indicações no momento. Verifique a internet ou a chave TMDB.")
            return
        }
        val firstPosterUrl = items.firstOrNull()?.posterUrl.orEmpty()
        items.forEach { item ->
            val radiusPx = dp(14).toFloat()
            val card = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(128), dp(188)).apply {
                    rightMargin = dp(8)
                }
                isFocusable = true
                isFocusableInTouchMode = true
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                    }
                }
                setBackgroundColor(Color.parseColor("#18202C"))
                foreground = makeBorderDrawable(focused = false, radiusPx = radiusPx)
            }

            val posterView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            card.addView(posterView)

            if (item.posterUrl.isNotEmpty()) {
                val cached = posterCache[item.posterUrl]
                if (cached != null) {
                    posterView.setImageBitmap(cached)
                    if (bgBlurView?.drawable == null && item.posterUrl == firstPosterUrl) {
                        updateBlurredBackground(item.posterUrl)
                    }
                } else {
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            val conn = (URL(item.posterUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 6000
                                readTimeout = 6000
                            }
                            conn.inputStream.use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream)
                                if (bmp != null) {
                                    posterCache[item.posterUrl] = bmp
                                    withContext(Dispatchers.Main) {
                                        posterView.setImageBitmap(bmp)
                                        if (bgBlurView?.drawable == null && item.posterUrl == firstPosterUrl) {
                                            updateBlurredBackground(item.posterUrl)
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            val metaBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(7))
                setBackgroundColor(Color.parseColor("#D9090D16"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            }
            metaBox.addView(TextView(this).apply {
                text = item.title
                setTextColor(Color.WHITE)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val typeLabel = if (item.mediaType == "tv") "Série" else "Filme"
            metaBox.addView(TextView(this).apply {
                text = "$typeLabel • ${item.genre} • ★ ${item.rating}"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 9.0f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val providerView = TextView(this).apply {
                val cachedProvider = providerCache[item.id]
                text = if (!cachedProvider.isNullOrBlank()) cachedProvider else ""
                visibility = if (!cachedProvider.isNullOrBlank()) View.VISIBLE else View.GONE
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 8.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            metaBox.addView(providerView)

            if (!providerCache.containsKey(item.id)) {
                lifecycleScope.launch {
                    val providerName = TmdbClient.fetchStreamingProviderBR(item.mediaType, item.id)
                    providerCache[item.id] = providerName
                    if (providerName.isNotBlank()) {
                        providerView.text = providerName
                        providerView.visibility = View.VISIBLE
                    }
                }
            }
            card.addView(metaBox)

            card.setOnFocusChangeListener { v, hasFocus ->
                (v as FrameLayout).foreground = makeBorderDrawable(focused = hasFocus, radiusPx = radiusPx)
                if (hasFocus && item.posterUrl.isNotEmpty()) {
                    updateBlurredBackground(item.posterUrl)
                }
                val s = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            }
            card.setOnClickListener {
                lifecycleScope.launch {
                    val (ytKey, _) = TmdbClient.fetchTrailerYouTubeKey(item.mediaType, item.id)
                    if (ytKey != null) {
                        val url = Uri.parse("https://www.youtube.com/watch?v=$ytKey")
                        val tizenPkg = findTizenTubePackage()
                        val tizenIntent = if (tizenPkg != null) {
                            Intent(Intent.ACTION_VIEW, url).apply { setPackage(tizenPkg) }
                        } else {
                            null
                        }
                        if (tizenIntent != null && tizenIntent.resolveActivity(packageManager) != null) {
                            startActivitySafe(tizenIntent)
                        } else {
                            startActivitySafe(Intent(Intent.ACTION_VIEW, url))
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Trailer não encontrado", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            container.addView(card)
        }

        if (showLoadMore) {
            val radiusPx = dp(14).toFloat()
            val moreCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(110), dp(188)).apply {
                    rightMargin = dp(8)
                }
                isFocusable = true
                isFocusableInTouchMode = true
                background = GradientDrawable().apply {
                    cornerRadius = radiusPx
                    setColor(Color.parseColor("#131A26"))
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = GradientDrawable().apply {
                        cornerRadius = radiusPx
                        setColor(Color.parseColor(if (hasFocus) "#0F2942" else "#131A26"))
                        setStroke(
                            dp(if (hasFocus) 3 else 1),
                            Color.parseColor(if (hasFocus) "#38BDF8" else "#44FFFFFF")
                        )
                    }
                    val s = if (hasFocus) 1.05f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(120).start()
                }
                setOnClickListener {
                    if (isLoadingMedia) return@setOnClickListener
                    if (isDiscover) {
                        discoverPage += 1
                        loadDiscover(reset = false)
                    } else {
                        trendingPage += 1
                        loadTrending(reset = false)
                    }
                }
            }
            moreCard.addView(TextView(this).apply {
                text = "+"
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 26f
                gravity = Gravity.CENTER
            })
            moreCard.addView(TextView(this).apply {
                text = "Mais títulos"
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.CENTER
            })
            container.addView(moreCard)
        }

        if (focusIndex != null && focusIndex in 0 until container.childCount) {
            container.post {
                container.getChildAt(focusIndex)?.requestFocus()
            }
        }
    }

    private fun addInfoCard(text: String) {
        contentContainer?.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(Color.LTGRAY)
                textSize = 14f
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
        )
    }

    private fun addTextCard(title: String, subtitle: String, onClick: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(180), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(10)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isFocusable = true
            isFocusableInTouchMode = true
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#18202C"))
            }
            setOnClickListener { onClick() }
        }
        box.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f
        })
        box.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
        })
        contentContainer?.addView(box)
    }

    private fun loadWeather() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val json = JSONObject(
                    URL("https://api.open-meteo.com/v1/forecast?latitude=-5.06&longitude=-42.46&current_weather=true").readText()
                )
                val temp = json.getJSONObject("current_weather").optDouble("temperature", 37.0)
                withContext(Dispatchers.Main) {
                    weatherText?.text = "${temp.toInt()}°C • Altos, PI"
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { weatherText?.text = "Altos, PI" }
            }
        }
    }

    private fun startActivitySafe(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Ação indisponível neste aparelho.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun findTizenTubePackage(): String? {
        return getLaunchableApps()
            .firstOrNull {
                val pkg = it.activityInfo.packageName.lowercase()
                val label = it.loadLabel(packageManager).toString().lowercase()
                pkg.contains("tizentube") || label.contains("tizentube")
            }
            ?.activityInfo?.packageName
    }
}

data class FootballMatch(
    val league: String,
    val flag: String,
    val date: String,
    val time: String,
    val home: String,
    val away: String,
    val channels: List<String>,
    val homeLogo: String = "",
    val awayLogo: String = ""
)

data class FlamengoLiveState(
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

    fun toJson(): String = JSONObject().apply {
        put("homeName", homeName)
        put("awayName", awayName)
        put("homeLogo", homeLogo)
        put("awayLogo", awayLogo)
        put("homeGoals", homeGoals ?: JSONObject.NULL)
        put("awayGoals", awayGoals ?: JSONObject.NULL)
        put("statusShort", statusShort)
        put("elapsed", elapsed ?: JSONObject.NULL)
        put("timestampMs", timestampMs ?: JSONObject.NULL)
    }.toString()
}

private fun parseFlamengoLiveJson(raw: String): FlamengoLiveState {
    val o = JSONObject(raw)
    return FlamengoLiveState(
        homeName = o.optString("homeName", "Flamengo"),
        awayName = o.optString("awayName", ""),
        homeLogo = o.optString("homeLogo", ""),
        awayLogo = o.optString("awayLogo", ""),
        homeGoals = if (o.isNull("homeGoals")) null else o.optInt("homeGoals"),
        awayGoals = if (o.isNull("awayGoals")) null else o.optInt("awayGoals"),
        statusShort = o.optString("statusShort", "NS"),
        elapsed = if (o.isNull("elapsed")) null else o.optInt("elapsed"),
        timestampMs = if (o.isNull("timestampMs")) null else o.optLong("timestampMs")
    )
}
