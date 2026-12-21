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
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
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
import java.util.Calendar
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

    private var bgLayer: FrameLayout? = null
    private var bgBlurView: ImageView? = null
    private var bgOverlayView: View? = null
    private var bgRequestedUrl: String? = null

    // Widget do Flamengo
    private var flamengoCard: LinearLayout? = null
    private var flamengoHeaderText: TextView? = null
    private var flamengoHomeLogo: ImageView? = null
    private var flamengoAwayLogo: ImageView? = null
    private var flamengoHomeName: TextView? = null
    private var flamengoAwayName: TextView? = null
    private var flamengoCenterText: TextView? = null
    private var flamengoMetaText: TextView? = null
    private var flamengoBadgeRow: LinearLayout? = null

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
    private val blurCache = ConcurrentHashMap<String, Bitmap>()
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

    // >>> COLE AQUI A SUA CHAVE DA API-FOOTBALL (entre as aspas) <<<
    private val apiFootballKey = "71556f5814154987381778c2767147ec"
    private val flamengoTeamId = 127

    // O widget do Flamengo fica logo abaixo do bloco de hora/data/temperatura.
    // Para afastar mais do bloco, aumente este número.
    private val widgetGapDp = 6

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
        loadTrending(reset = true)
        // Futebol e polling do Flamengo são iniciados no onResume (evita carregar duas vezes).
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

    // ------------------------------------------------------------------
    // FUNDO BORRADO
    // ------------------------------------------------------------------

    private fun setupBlurredBackground() {
        val contentRoot = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (bgLayer != null) return

        window.setBackgroundDrawable(ColorDrawable(Color.parseColor("#090D16")))

        val img = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 1.0f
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
                    Color.parseColor("#33090D16"),
                    Color.parseColor("#55090D16"),
                    Color.parseColor("#B3090D16")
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

        // Deixa a tela principal transparente para o fundo borrado aparecer atrás dela.
        for (i in 1 until contentRoot.childCount) {
            contentRoot.getChildAt(i).background = null
        }
    }

    private fun updateBlurredBackground(posterUrl: String) {
        if (posterUrl.isBlank()) return
        bgRequestedUrl = posterUrl
        val ready = blurCache[posterUrl]
        if (ready != null) {
            bgBlurView?.setImageBitmap(ready)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val src = posterCache[posterUrl]
                    ?: fetchBitmapWithTimeout(posterUrl)?.also { posterCache[posterUrl] = it }
                    ?: return@launch
                val blurred = makeBlurred(src)
                blurCache[posterUrl] = blurred
                withContext(Dispatchers.Main) {
                    if (bgRequestedUrl == posterUrl) {
                        bgBlurView?.setImageBitmap(blurred)
                    }
                }
            } catch (e: Exception) {
                // sem fundo para este título
            }
        }
    }

    private fun makeBlurred(src: Bitmap): Bitmap {
        val w = 64
        val h = (64f * src.height / src.width.coerceAtLeast(1)).toInt().coerceIn(36, 160)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        var a = pixels
        var b = IntArray(w * h)
        repeat(3) {
            blurPass(a, b, w, h, 4, true)
            blurPass(b, a, w, h, 4, false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (line in 0 until lines) {
            for (i in 0 until len) {
                var sa = 0
                var sr = 0
                var sg = 0
                var sb = 0
                var n = 0
                for (k in -r..r) {
                    val j = (i + k).coerceIn(0, len - 1)
                    val idx = if (horizontal) line * w + j else j * w + line
                    val p = src[idx]
                    sa += p ushr 24
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                    n++
                }
                val o = if (horizontal) line * w + i else i * w + line
                dst[o] = ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
            }
        }
    }

    // ------------------------------------------------------------------
    // ABAS DO TOPO
    // ------------------------------------------------------------------

    private fun applyPillStyle(btn: Button?, active: Boolean, focused: Boolean) {
        if (btn == null) return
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
        val scale = if (focused) 1.03f else 1.0f
        btn.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
    }

    private fun refreshTabs() {
        applyPillStyle(btnDiscover, activeTab == "discover", btnDiscover?.isFocused == true)
        applyPillStyle(btnTrending, activeTab == "trending", btnTrending?.isFocused == true)
    }

    private fun setupTopFilters() {
        val discoverId = resources.getIdentifier("btnDiscover", "id", packageName)
        val trendingId = resources.getIdentifier("btnTrending", "id", packageName)
        val footballId = resources.getIdentifier("btnFootball", "id", packageName)

        btnDiscover = if (discoverId != 0) findViewById(discoverId) else null
        btnTrending = if (trendingId != 0) findViewById(trendingId) else null
        if (footballId != 0) {
            findViewById<View?>(footballId)?.visibility = View.GONE
        }

        btnDiscover?.setOnFocusChangeListener { _, _ -> refreshTabs() }
        btnTrending?.setOnFocusChangeListener { _, _ -> refreshTabs() }

        btnDiscover?.setOnClickListener {
            loadDiscover(reset = true)
        }
        btnTrending?.setOnClickListener {
            loadTrending(reset = true)
        }

        refreshTabs()
    }

    // ------------------------------------------------------------------
    // WIDGET DO FLAMENGO
    // ------------------------------------------------------------------

    private fun makeTeamColumn(): Triple<LinearLayout, ImageView, TextView> {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val logo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val name = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.WHITE)
            maxLines = 1
            maxWidth = dp(92)
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
        }
        col.addView(logo)
        col.addView(name)
        return Triple(col, logo, name)
    }

    private fun setupFlamengoCard() {
        if (flamengoCard != null) return
        val contentRoot = findViewById<FrameLayout>(android.R.id.content) ?: return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#EB1A0B12"))
                setStroke(dp(2), Color.parseColor("#CCEF4444"))
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.LEFT
            ).apply {
                topMargin = dp(72)
                leftMargin = dp(8)
            }
            visibility = View.GONE
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            elevation = dp(8).toFloat()
        }

        val header = TextView(this).apply {
            textSize = 9.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FCA5A5"))
            maxLines = 1
            gravity = Gravity.CENTER
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        val home = makeTeamColumn()
        val away = makeTeamColumn()
        val center = TextView(this).apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = dp(70)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }
        row.addView(home.first)
        row.addView(center)
        row.addView(away.first)

        val meta = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            maxLines = 1
            gravity = Gravity.CENTER
        }
        val badges = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        card.addView(header)
        card.addView(row)
        card.addView(meta)
        card.addView(badges)

        contentRoot.addView(card)

        contentRoot.viewTreeObserver.addOnGlobalLayoutListener { positionFlamengoCard() }

        flamengoCard = card
        flamengoHeaderText = header
        flamengoHomeLogo = home.second
        flamengoHomeName = home.third
        flamengoAwayLogo = away.second
        flamengoAwayName = away.third
        flamengoCenterText = center
        flamengoMetaText = meta
        flamengoBadgeRow = badges

        val cachedLiveJson = prefs.getString("flamengo_live_cache", null)
        if (!cachedLiveJson.isNullOrBlank()) {
            try {
                currentFlamengoLive = parseFlamengoLiveJson(cachedLiveJson)
            } catch (e: Exception) {
                // cache inválido: ignora
            }
        }
        renderFlamengoCard()
    }

    private fun positionFlamengoCard() {
        val card = flamengoCard ?: return
        if (card.visibility != View.VISIBLE) return
        val root = findViewById<View>(android.R.id.content) ?: return
        val lp = card.layoutParams as? FrameLayout.LayoutParams ?: return
        val anchor = weatherText ?: return
        if (anchor.height == 0 || root.width == 0) return

        val rootLoc = IntArray(2)
        root.getLocationOnScreen(rootLoc)

        // Bloco de informações (hora/data/temperatura): usa o container do texto da
        // temperatura, a não ser que ele ocupe a tela quase toda.
        val parentView = anchor.parent as? View
        val block: View =
            if (parentView != null && parentView.width in 1..(root.width * 6 / 10)) parentView else anchor

        val blockLoc = IntArray(2)
        block.getLocationOnScreen(blockLoc)
        val blockLeft = blockLoc[0] - rootLoc[0]
        val blockRight = blockLeft + block.width
        val blockBottom = (blockLoc[1] - rootLoc[1]) + block.height

        card.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val cardW = card.measuredWidth

        // Se o bloco está na metade direita da tela, alinha o card pela direita; senão, pela esquerda.
        val blockInRightHalf = (blockLeft + blockRight) / 2 > root.width / 2
        var left = if (blockInRightHalf) blockRight - cardW else blockLeft
        val maxLeft = (root.width - cardW - dp(8)).coerceAtLeast(dp(8))
        left = left.coerceIn(dp(8), maxLeft)
        val top = blockBottom + dp(widgetGapDp)

        if (lp.leftMargin != left || lp.topMargin != top) {
            lp.leftMargin = left
            lp.topMargin = top
            card.layoutParams = lp
        }
    }

    private fun isFlamengo(m: FootballMatch): Boolean =
        m.home.contains("Flamengo", true) || m.away.contains("Flamengo", true)

    private fun findFlamengoJsonMatch(live: FlamengoLiveState?): FootballMatch? {
        val fla = footballMatches.filter { isFlamengo(it) }
        if (fla.isEmpty()) return null
        if (live == null) return fla.first()
        val opponent = if (live.homeName.contains("Flamengo", true)) live.awayName else live.homeName
        val key = opponent.lowercase().split(" ", "-").firstOrNull { it.length >= 3 } ?: ""
        if (key.isNotEmpty()) {
            val found = fla.firstOrNull { (it.home + " " + it.away).lowercase().contains(key) }
            if (found != null) return found
        }
        return fla.first()
    }

    private fun renderFlamengoCard() {
        val card = flamengoCard ?: return
        if (activeTab == "football") {
            card.visibility = View.GONE
            return
        }

        val live = currentFlamengoLive
        val flaJson = findFlamengoJsonMatch(live)

        if (live == null && flaJson == null) {
            flamengoHeaderText?.text = "PRÓXIMO JOGO • FLAMENGO"
            flamengoCenterText?.text = "VS"
            flamengoHomeName?.text = "Flamengo"
            flamengoAwayName?.text = "A definir"
            flamengoMetaText?.text = "Sem informações do jogo ainda"
            flamengoBadgeRow?.removeAllViews()
            bindTeamBadgeOrLogo("", "Flamengo", flamengoHomeLogo, 38)
            bindTeamBadgeOrLogo("", "?", flamengoAwayLogo, 38)
            card.visibility = View.VISIBLE
            card.post { positionFlamengoCard() }
            return
        }

        val homeName = live?.homeName ?: flaJson?.home ?: "Flamengo"
        val awayName = live?.awayName ?: flaJson?.away ?: ""
        val homeLogoUrl = live?.homeLogo?.takeIf { it.isNotBlank() } ?: flaJson?.homeLogo ?: ""
        val awayLogoUrl = live?.awayLogo?.takeIf { it.isNotBlank() } ?: flaJson?.awayLogo ?: ""

        val homeGoals = live?.homeGoals
        val awayGoals = live?.awayGoals
        val showScore = live != null && (live.isLive || live.isFinished) &&
            homeGoals != null && awayGoals != null

        val header = when {
            live != null && live.isLive -> "AO VIVO • " + (live.elapsed?.let { "$it'" } ?: live.statusShort)
            live != null && live.isFinished -> "ENCERRADO • FLAMENGO"
            else -> "PRÓXIMO JOGO • FLAMENGO"
        }

        val liveTs = live?.timestampMs
        val whenText = when {
            liveTs != null -> formatKickoff(liveTs)
            flaJson != null -> "${flaJson.date} • ${flaJson.time}"
            else -> ""
        }

        flamengoHeaderText?.text = header
        flamengoCenterText?.text = if (showScore) "$homeGoals x $awayGoals" else "VS"
        flamengoHomeName?.text = homeName
        flamengoAwayName?.text = awayName
        flamengoMetaText?.text = whenText

        val badges = flamengoBadgeRow
        badges?.removeAllViews()
        val channels = flaJson?.channels?.filter { it.isNotBlank() } ?: emptyList()
        if (channels.isEmpty()) {
            badges?.addView(createChannelBadge("A confirmar"))
        } else {
            channels.take(3).forEach { badges?.addView(createChannelBadge(it)) }
        }

        bindTeamBadgeOrLogo(homeLogoUrl, homeName, flamengoHomeLogo, 38)
        bindTeamBadgeOrLogo(awayLogoUrl, awayName, flamengoAwayLogo, 38)

        card.visibility = View.VISIBLE
        card.post { positionFlamengoCard() }
    }

    // ------------------------------------------------------------------
    // DADOS DE FUTEBOL
    // ------------------------------------------------------------------

    private fun loadFootballMatches(openList: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val raw = fetchTextWithTimeout(matchesUrl)
                prefs.edit().putString("cached_jogos_json", raw).apply()
                parseAndShowFootball(raw, openList)
            } catch (e: Exception) {
                val cached = prefs.getString("cached_jogos_json", null)
                if (!cached.isNullOrBlank()) {
                    try {
                        parseAndShowFootball(cached, openList)
                    } catch (e2: Exception) {
                        // cache também inválido
                    }
                } else if (openList) {
                    withContext(Dispatchers.Main) {
                        flamengoCard?.visibility = View.GONE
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
            } else {
                renderFlamengoCard()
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
                val ts = live?.timestampMs
                val threeH = 3 * 60 * 60 * 1000L
                val isLiveMatch = live?.isLive == true
                val isFinished = live?.isFinished == true
                val nearKickoff = ts != null && kotlin.math.abs(ts - now) <= 30 * 60 * 1000L && !isFinished
                val soonBefore = ts != null && ts > now && (ts - now) <= threeH
                val recentAfter = ts != null && ts <= now && (now - ts) <= threeH
                val stale = ts != null && (now - ts) > threeH

                // Perto do jogo ou ao vivo: busca o jogo de hoje (traz o placar).
                // Fora disso: busca o próximo jogo.
                val useTodayQuery = isLiveMatch || soonBefore || recentAfter

                val minIntervalMs = when {
                    isLiveMatch -> 3 * 60 * 1000L
                    nearKickoff -> 5 * 60 * 1000L
                    (soonBefore || recentAfter) && isFinished -> 60 * 60 * 1000L
                    soonBefore || recentAfter -> 30 * 60 * 1000L
                    stale -> 30 * 60 * 1000L
                    else -> 12 * 60 * 60 * 1000L
                }

                val keyConfigured = !apiFootballKey.startsWith("COLE_")
                val shouldFetch = keyConfigured && (now - lastFetch) >= minIntervalMs && countToday < 95
                if (shouldFetch) {
                    fetchFlamengoFromApi(dayKey, countToday, now, useTodayQuery)
                }

                delay(60_000L)
            }
        }
    }

    private suspend fun fetchFlamengoFromApi(
        dayKey: String,
        currentCount: Int,
        nowMs: Long,
        useTodayQuery: Boolean
    ) {
        var conn: HttpURLConnection? = null
        try {
            val query = if (useTodayQuery) {
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                fmt.timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
                val today = fmt.format(Date(nowMs))
                "team=$flamengoTeamId&date=$today&timezone=America/Sao_Paulo"
            } else {
                "team=$flamengoTeamId&next=1"
            }

            val url = URL("https://v3.football.api-sports.io/fixtures?$query")
            val c = url.openConnection() as HttpURLConnection
            conn = c
            c.connectTimeout = 7000
            c.readTimeout = 7000
            c.requestMethod = "GET"
            c.setRequestProperty("x-apisports-key", apiFootballKey)

            val code = c.responseCode
            prefs.edit()
                .putLong("flamengo_api_last_fetch", nowMs)
                .putString("flamengo_api_day", dayKey)
                .putInt("flamengo_api_count", currentCount + 1)
                .apply()

            if (code !in 200..299) {
                return
            }

            val body = c.inputStream.bufferedReader().use { it.readText() }

            val root = JSONObject(body)
            val resp = root.optJSONArray("response") ?: return
            if (resp.length() == 0) return

            val fixtureObj = resp.getJSONObject(0)
            val fixture = fixtureObj.getJSONObject("fixture")
            val status = fixture.getJSONObject("status")
            val shortStatus = status.optString("short", "NS")
            val elapsed: Int? = if (status.isNull("elapsed")) null else status.optInt("elapsed")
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
                if (activeTab != "football") {
                    renderFlamengoCard()
                }
            }
        } catch (e: Exception) {
            // sem internet ou erro da API: tenta de novo no próximo ciclo
        } finally {
            conn?.disconnect()
        }
    }

    // ------------------------------------------------------------------
    // LISTA DE FUTEBOL (JOGOS DO DIA)
    // ------------------------------------------------------------------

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
            textSize = 9f
            setTextColor(Color.parseColor(fgHex))
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
                topMargin = dp(5)
            }
        }
    }

    // true = é hoje, false = não é hoje, null = não deu para entender a data
    private fun isMatchToday(m: FootballMatch): Boolean? {
        val d = m.date.trim().lowercase()
        if (d.isBlank()) return null
        if (d.contains("hoje")) return true
        if (d.contains("amanh") || d.contains("ontem")) return false

        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Sao_Paulo"))
        val y = cal.get(Calendar.YEAR)
        val mo = cal.get(Calendar.MONTH) + 1
        val da = cal.get(Calendar.DAY_OF_MONTH)

        val iso = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(d)
        if (iso != null) {
            val yy = iso.groupValues[1].toInt()
            val mm = iso.groupValues[2].toInt()
            val dd = iso.groupValues[3].toInt()
            return yy == y && mm == mo && dd == da
        }
        val br = Regex("(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?").find(d)
        if (br != null) {
            val dd = br.groupValues[1].toInt()
            val mm = br.groupValues[2].toInt()
            val yRaw = br.groupValues[3]
            val yy = when {
                yRaw.isEmpty() -> y
                yRaw.length == 2 -> 2000 + yRaw.toInt()
                else -> yRaw.toInt()
            }
            return yy == y && mm == mo && dd == da
        }
        return null
    }

    private fun renderFootballList() {
        val container = contentContainer ?: return
        activeTab = "football"
        refreshTabs()
        flamengoCard?.visibility = View.GONE
        sectionTitle?.textSize = 11f
        container.removeAllViews()

        if (footballMatches.isEmpty()) {
            sectionTitle?.text = "FUTEBOL"
            addInfoCard("Nenhum jogo encontrado em jogos.json.")
            return
        }

        val todayList = footballMatches.filter { isMatchToday(it) != false }
        val listToShow: List<FootballMatch>
        if (todayList.isNotEmpty()) {
            listToShow = todayList
            sectionTitle?.text = "JOGOS DE HOJE (${todayList.size})"
        } else {
            listToShow = footballMatches.take(30)
            sectionTitle?.text = "PRÓXIMOS JOGOS (sem jogos hoje)"
        }

        val ordered = listToShow.sortedWith(
            compareByDescending<FootballMatch> { isFlamengo(it) }.thenBy { it.time }
        )

        val flaMatch = findFlamengoJsonMatch(currentFlamengoLive)

        ordered.forEach { match ->
            val isFla = isFlamengo(match)
            val live = if (match === flaMatch) currentFlamengoLive else null

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(dp(268), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(10)
                }
                setPadding(dp(14), dp(11), dp(14), dp(12))
                isFocusable = true
                isFocusableInTouchMode = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor(if (isFla) "#E62A1018" else "#E6131C2B"))
                    setStroke(dp(if (isFla) 2 else 1), Color.parseColor(if (isFla) "#CCEF4444" else "#44FFFFFF"))
                }
                setOnFocusChangeListener { v, hasFocus ->
                    val s = if (hasFocus) 1.04f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(110).start()
                    v.background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(Color.parseColor(if (isFla) "#E62A1018" else "#E6131C2B"))
                        if (hasFocus) {
                            setStroke(dp(3), Color.parseColor("#38BDF8"))
                        } else {
                            setStroke(dp(if (isFla) 2 else 1), Color.parseColor(if (isFla) "#CCEF4444" else "#44FFFFFF"))
                        }
                    }
                }
            }

            // Linha 1: campeonato e data
            card.addView(TextView(this).apply {
                text = "${match.flag} ${match.league} • ${match.date}".trim()
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 10f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })

            // Linha 2: escudos, horário/placar
            val liveHomeGoals = live?.homeGoals
            val liveAwayGoals = live?.awayGoals
            val showScore = live != null && (live.isLive || live.isFinished) &&
                liveHomeGoals != null && liveAwayGoals != null

            val centerBig = if (showScore) "$liveHomeGoals x $liveAwayGoals" else match.time
            val centerSmall = when {
                live != null && live.isLive -> "AO VIVO " + (live.elapsed?.let { "$it'" } ?: "")
                live != null && live.isFinished -> "ENCERRADO"
                else -> ""
            }

            val teamsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(2))
            }

            val homeCol = makeTeamColumn()
            val awayCol = makeTeamColumn()
            homeCol.first.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            awayCol.first.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            homeCol.third.text = match.home
            awayCol.third.text = match.away
            homeCol.third.maxWidth = dp(100)
            awayCol.third.maxWidth = dp(100)

            val fallbackHomeLogo =
                if (live?.homeName?.contains("Flamengo", true) == true) live.homeLogo else ""
            val fallbackAwayLogo =
                if (live?.awayName?.contains("Flamengo", true) == true) live.awayLogo else ""
            bindTeamBadgeOrLogo(match.homeLogo.ifBlank { fallbackHomeLogo }, match.home, homeCol.second, 38)
            bindTeamBadgeOrLogo(match.awayLogo.ifBlank { fallbackAwayLogo }, match.away, awayCol.second, 38)

            val centerCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12)
                }
            }
            centerCol.addView(TextView(this).apply {
                text = centerBig
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                textSize = 18f
                gravity = Gravity.CENTER
                minWidth = dp(64)
            })
            if (centerSmall.isNotBlank()) {
                centerCol.addView(TextView(this).apply {
                    text = centerSmall
                    setTextColor(Color.parseColor("#FCA5A5"))
                    textSize = 9f
                    gravity = Gravity.CENTER
                })
            }

            teamsRow.addView(homeCol.first)
            teamsRow.addView(centerCol)
            teamsRow.addView(awayCol.first)
            card.addView(teamsRow)

            // Linha 3: emissoras
            val badgesRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val channels = match.channels.filter { it.isNotBlank() }
            if (channels.isEmpty()) {
                badgesRow.addView(createChannelBadge("A confirmar"))
            } else {
                channels.take(3).forEach { ch -> badgesRow.addView(createChannelBadge(ch)) }
            }
            card.addView(badgesRow)

            container.addView(card)
        }

        container.post { container.getChildAt(0)?.requestFocus() }
    }

    private fun bindTeamBadgeOrLogo(url: String, teamName: String, target: ImageView?, sizeDp: Int = 24) {
        val view = target ?: return
        view.visibility = View.VISIBLE
        if (url.isNotBlank()) {
            loadLogoInto(url, view)
            return
        }
        val initials = teamName.trim().split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "FC" }

        val size = dp(sizeDp)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.38f
            textAlign = Paint.Align.CENTER
        }
        val yPos = size / 2f - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(initials, size / 2f, yPos, textPaint)
        view.setImageBitmap(bmp)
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
                val bmp = fetchBitmapWithTimeout(url)
                if (bmp != null) {
                    logoCache[url] = bmp
                    withContext(Dispatchers.Main) { view.setImageBitmap(bmp) }
                }
            } catch (e: Exception) {
                // sem logo: segue sem imagem
            }
        }
    }

    private fun parseIsoToMillis(iso: String): Long? {
        if (iso.isBlank()) return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (p in patterns) {
            try {
                val sdf = SimpleDateFormat(p, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(iso)
                if (parsed != null) return parsed.time
            } catch (e: Exception) {
                // tenta o próximo formato
            }
        }
        return null
    }

    private fun formatKickoff(ms: Long): String {
        val sdf = SimpleDateFormat("EEE dd/MM 'às' HH:mm", Locale("pt", "BR"))
        sdf.timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
        val raw = sdf.format(Date(ms)).replace(".", "")
        return raw.replaceFirstChar { it.uppercase() }
    }

    // ------------------------------------------------------------------
    // BARRA DE UTILIDADES
    // ------------------------------------------------------------------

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
            "football" to "Futebol",
            "hdmi" to "HDMI"
        )

        actions.forEachIndexed { idx, pair ->
            val kind = pair.first
            val label = pair.second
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
                    "football" -> {
                        activeTab = "football"
                        refreshTabs()
                        flamengoCard?.visibility = View.GONE
                        loadFootballMatches(openList = true)
                    }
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
            "football" -> {
                val cx = w / 2f
                val cy = h / 2f
                val r = dp(6).toFloat()
                canvas.drawCircle(cx, cy, r, paint)
                canvas.drawCircle(cx, cy, r * 0.35f, paint)
                for (i in 0 until 5) {
                    val angle = Math.toRadians((i * 72 - 90).toDouble())
                    val x2 = cx + (Math.cos(angle) * r).toFloat()
                    val y2 = cy + (Math.sin(angle) * r).toFloat()
                    canvas.drawLine(cx, cy, x2, y2, paint)
                }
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

    // ------------------------------------------------------------------
    // APPS / DOCK
    // ------------------------------------------------------------------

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
            val bannerOrIcon: Drawable? = try {
                resolveInfo.activityInfo.loadBanner(pm)
                    ?: resolveInfo.activityInfo.applicationInfo.loadBanner(pm)
                    ?: resolveInfo.loadIcon(pm)
            } catch (e: Exception) {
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
            } catch (e: Exception) {
                // tenta a próxima opção
            }
        }
        Toast.makeText(this, "Use o botão Input do controle para HDMI $port", Toast.LENGTH_SHORT).show()
    }

    private fun showRecentApps() {
        loadRecentPackages()
        flamengoCard?.visibility = View.GONE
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
            } catch (e: Exception) {
                pkg
            }
            addTextCard(label, "Abrir aplicativo") { launchPackage(pkg) }
        }
    }

    // ------------------------------------------------------------------
    // FILMES E SÉRIES
    // ------------------------------------------------------------------

    private fun loadTrending(reset: Boolean = true) {
        if (isLoadingMedia) return
        activeTab = "trending"
        refreshTabs()
        renderFlamengoCard()
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "EM ALTA (PT-BR)"
        val focusIndex: Int? = if (reset) null else (trendingItems.size - 1).coerceAtLeast(0)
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
        refreshTabs()
        renderFlamengoCard()
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "DESCUBRA"
        val focusIndex: Int? = if (reset) null else (discoverItems.size - 1).coerceAtLeast(0)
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

        // Já mostra o fundo borrado do primeiro título, antes mesmo de focar em algum.
        val firstPoster = items.firstOrNull()?.posterUrl
        if (!firstPoster.isNullOrBlank()) {
            updateBlurredBackground(firstPoster)
        }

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
                } else {
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            val bmp = fetchBitmapWithTimeout(item.posterUrl)
                            if (bmp != null) {
                                posterCache[item.posterUrl] = bmp
                                withContext(Dispatchers.Main) { posterView.setImageBitmap(bmp) }
                            }
                        } catch (e: Exception) {
                            // sem poster: segue sem imagem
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
                    try {
                        val providerName = TmdbClient.fetchStreamingProviderBR(item.mediaType, item.id)
                        providerCache[item.id] = providerName
                        if (providerName.isNotBlank()) {
                            providerView.text = providerName
                            providerView.visibility = View.VISIBLE
                        }
                    } catch (e: Exception) {
                        // sem provedor: segue sem texto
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
                    try {
                        val trailer = TmdbClient.fetchTrailerYouTubeKey(item.mediaType, item.id)
                        val ytKey = trailer.first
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
                    } catch (e: Exception) {
                        Toast.makeText(this@MainActivity, "Não foi possível buscar o trailer", Toast.LENGTH_SHORT).show()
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

    // ------------------------------------------------------------------
    // CLIMA E REDE
    // ------------------------------------------------------------------

    private fun loadWeather() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val raw = fetchTextWithTimeout(
                    "https://api.open-meteo.com/v1/forecast?latitude=-5.06&longitude=-42.46&current_weather=true"
                )
                val json = JSONObject(raw)
                val temp = json.getJSONObject("current_weather").optDouble("temperature", 37.0)
                withContext(Dispatchers.Main) {
                    weatherText?.text = "${temp.toInt()}°C • Altos, PI"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { weatherText?.text = "Altos, PI" }
            }
        }
    }

    private fun fetchTextWithTimeout(rawUrl: String): String {
        val conn = URL(rawUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 7000
        conn.readTimeout = 7000
        conn.requestMethod = "GET"
        try {
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchBitmapWithTimeout(rawUrl: String): Bitmap? {
        val conn = URL(rawUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 7000
        conn.readTimeout = 7000
        conn.requestMethod = "GET"
        try {
            return conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            conn.disconnect()
        }
    }

    private fun startActivitySafe(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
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

    fun toJson(): String {
        val o = JSONObject()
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
