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

    private var bgBlurView: ImageView? = null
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
        startFlamengoSmartPolling()
        loadTrending(reset = true)
    }

    override fun onResume() {
        super.onResume()
        loadFootballMatches(openList = activeTab == "football")
        startFlamengoSmartPolling()
    }

    override fun onPause() {
        super.onPause()
        flamengoPollingJob?.cancel()
    }

    private fun setupBlurredBackground() {
        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as? ViewGroup ?: return
        if (bgBlurView != null) return
        val img = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.28f
        }
        bgBlurView = img
        root.addView(img, 0)
    }

    private fun updateBlurredBackground(posterUrl: String) {
        val view = bgBlurView ?: return
        val bmp = posterCache[posterUrl] ?: return
        val small = Bitmap.createScaledBitmap(bmp, 48, 27, true)
        val blurred = Bitmap.createScaledBitmap(
            small,
            bmp.width.coerceAtLeast(1),
            bmp.height.coerceAtLeast(1),
            true
        )
        view.setImageBitmap(blurred)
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
                    text = "Futebol"
                    isAllCaps = false
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = 0
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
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
        val weather = weatherText ?: return
        val parent = weather.parent as? ViewGroup ?: return
        if (flamengoCard != null) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#CC1A0B12"))
                setStroke(dp(1), Color.parseColor("#66EF4444"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
            visibility = View.GONE
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val homeLogo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val scoreTv = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.WHITE)
            maxLines = 1
            setPadding(dp(6), 0, dp(6), 0)
        }
        val awayLogo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        topRow.addView(homeLogo)
        topRow.addView(scoreTv)
        topRow.addView(awayLogo)

        val metaTv = TextView(this).apply {
            textSize = 9.5f
            setTextColor(Color.parseColor("#FCA5A5"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        }

        card.addView(topRow)
        card.addView(metaTv)

        val weatherIdx = parent.indexOfChild(weather)
        parent.addView(card, (weatherIdx + 1).coerceAtMost(parent.childCount))

        flamengoCard = card
        flamengoHomeLogo = homeLogo
        flamengoAwayLogo = awayLogo
        flamengoScoreText = scoreTv
        flamengoMetaText = metaTv

        val cachedLiveJson = prefs.getString("flamengo_live_cache", null)
        if (!cachedLiveJson.isNullOrBlank()) {
            runCatching {
                currentFlamengoLive = parseFlamengoLiveJson(cachedLiveJson)
                renderFlamengoCard()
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
            renderFlamengoCard()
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

            if (code !in 200..299) return
            val body = conn.inputStream.bufferedReader().use { it.readText() }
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
            withContext(Dispatchers.Main) { renderFlamengoCard() }