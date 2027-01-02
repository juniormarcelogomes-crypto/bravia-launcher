package com.joao.bravialauncher

import android.Manifest
import android.app.ActivityManager
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // --- Views principais ---
    private lateinit var bgBaseGradient: View
    private lateinit var bgBlurView: ImageView
    private lateinit var bgScrim: View

    private lateinit var btnDiscover: Button
    private lateinit var btnTrending: Button
    private lateinit var btnWatchLater: LinearLayout
    private lateinit var watchLaterIcon: ImageView
    private lateinit var watchLaterLabel: TextView
    private lateinit var utilitiesBar: LinearLayout

    private lateinit var weatherTemp: TextView
    private lateinit var weatherCondition: TextView
    private lateinit var weatherMeta: TextView
    private lateinit var flamengoHost: LinearLayout

    private lateinit var sectionTitle: TextView
    private lateinit var sectionSubtitle: TextView
    private lateinit var contentScroll: ScrollView
    private lateinit var contentContainer: LinearLayout
    private lateinit var footballScroll: ScrollView
    private lateinit var footballGrid: GridLayout

    private lateinit var dockSection: LinearLayout
    private lateinit var dockLabel: TextView
    private lateinit var dockHint: TextView
    private lateinit var dockScroll: HorizontalScrollView
    private lateinit var dockContainer: LinearLayout

    private lateinit var voiceBanner: LinearLayout
    private lateinit var voiceDot: View
    private lateinit var voiceStatusText: TextView

    private lateinit var appsDrawerOverlay: FrameLayout
    private lateinit var hdmiBarOverlay: FrameLayout

    // --- Widget compacto do Flamengo ---
    private var flamengoCard: LinearLayout? = null
    private var flamengoLeagueText: TextView? = null
    private var flamengoHomeLogo: ImageView? = null
    private var flamengoAwayLogo: ImageView? = null
    private var flamengoHomeName: TextView? = null
    private var flamengoAwayName: TextView? = null
    private var flamengoCenterText: TextView? = null
    private var flamengoMetaText: TextView? = null
    private var flamengoBadgeRow: LinearLayout? = null

    // --- Utilidades ---
    private val utilityViews = mutableMapOf<String, FrameLayout>()
    private val utilityIcons = mutableMapOf<String, ImageView>()

    // --- Estado ---
    private var activeTab = "discover" // trending | discover | watch_later | football
    private var previousContentTab = "discover"

    // Overlays (gaveta de apps e lista HDMI)
    private var focusBeforeOverlay: View? = null
    private var discoverPage = 1
    private val discoverItems = mutableListOf<MediaItem>()
    private var trendingPage = 1
    private val trendingItems = mutableListOf<MediaItem>()
    private var isLoadingMedia = false
    private var bgRequestedUrl: String? = null
    private val providerCache = mutableMapOf<String, String>()
    private val imdbCache = mutableMapOf<String, String>()

    // Dock / organização / multitarefas
    private val recentPackages = mutableListOf<String>()
    private var isRecentsMode = false
    private var isReorderMode = false
    private var reorderingPackage: String? = null

    // Futebol
    private val footballMatches = mutableListOf<FootballMatch>()
    private var cachedFixtures: List<FixtureSnapshot> = emptyList()
    private val isFetchingFixtures = java.util.concurrent.atomic.AtomicBoolean(false)
    private var expandedMatchKey: String? = null
    private val goalsMemory = mutableMapOf<String, List<GoalEvent>>()
    private val goalsLoading = mutableSetOf<String>()
    private var weatherJob: Job? = null
    private var flamengoPollingJob: Job? = null
    private var currentFlamengoLive: FlamengoLiveState? = null
    private val apiFootballKey = BuildConfig.API_FOOTBALL_KEY

    // Voz
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListeningVoice = false
    private var micPulseJob: Job? = null

    // Detecção confiável de clique curto vs long press na tecla Apps
    private var appsKeyDownTime = 0L
    private var appsKeyLongTriggered = false
    private val longPressThresholdMs = 550L

    // Armazenamento
    private val prefs by lazy { getSharedPreferences("bravia_launcher_prefs", Context.MODE_PRIVATE) }
    private val watchLaterStore by lazy { WatchLaterStore(prefs) }

    private val defaultPinnedPackages = listOf(
        "com.globo.globotv",
        "com.disney.disneyplus",
        "com.claro.tvmais",
        "io.gh.reisxd.tizentube.cobalt",
        "com.google.android.youtube.tv"
    )

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginSpeechRecognition()
        } else {
            showToast("Permissão de microfone negada. Ative para usar comandos de voz.")
        }
    }

    // ------------------------------------------------------------------
    // CICLO DE VIDA
    // ------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupScreenRules()
        setupBackgroundTheme()
        loadRecentPackages()
        setupTopNavigation()
        setupUtilityBar()
        setupFlamengoWidget()
        setupVoiceBanner()
        showCachedWeather()
        rebuildDock()

        loadWeather()
        cachedFixtures = FootballRepository.loadCachedFixtures(prefs)
        if (!hasTrailerReturn()) showHome()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })

        addOnNewIntentListener { handleLauncherIntent(it) }
        handleLauncherIntent(intent)
    }

    private fun setupScreenRules() {
        val header = findViewById<View>(R.id.sectionHeaderRow)
        val tabs = findViewById<View>(R.id.navTabsRow)
        sectionTitle.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val t = s.toString()
                header.visibility = if (t == "DESCUBRA" || t.startsWith("EM ALTA")) View.GONE else View.VISIBLE
                tabs.visibility = if (activeTab == "football") View.GONE else View.VISIBLE
            }
        })

        // O cursor fica dentro da função aberta
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            val area: ViewGroup = when {
                appsDrawerOverlay.visibility == View.VISIBLE -> appsDrawerOverlay
                hdmiBarOverlay.visibility == View.VISIBLE -> hdmiBarOverlay
                footballScroll.visibility == View.VISIBLE -> findViewById(R.id.footballScroll)
                else -> return@addOnGlobalFocusChangeListener
            }
            fun inside(v: View?): Boolean =
                v != null && generateSequence(v) { it.parent as? View }.any {
                    // No Futebol, os ícones do topo também são alcançáveis
                    it === area || (area.id == R.id.footballScroll && it.id == R.id.topBar)
                }
            if (new != null && !inside(new)) {
                area.post {
                    if (area.isShown && !inside(currentFocus)) {
                        if (old != null && inside(old) && old.isAttachedToWindow) old.requestFocus()
                        else area.requestFocus()
                    }
                }
            }
        }
    }

    /** Esquerda e direita não mudam de fileira (em "Todos os apps" a ordem continua de propósito). */
    private fun keepsRow(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            else -> null
        }
        val current = currentFocus
        if (direction != null && current != null && event.action == KeyEvent.ACTION_DOWN &&
            appsDrawerOverlay.visibility != View.VISIBLE
        ) {
            val next = current.focusSearch(direction) ?: return true
            val a = IntArray(2).also { current.getLocationOnScreen(it) }
            val b = IntArray(2).also { next.getLocationOnScreen(it) }
            val sameRow = a[1] < b[1] + next.height && b[1] < a[1] + current.height
            if (!sameRow) return true
        }
        return false
    }

    private fun handleLauncherIntent(i: Intent) {
        if (i.action == Intent.ACTION_ALL_APPS) {
            if (!i.getBooleanExtra(AppsKeyService.EXTRA_RECENTS, false)) {
                openAllAppsDrawer()
            } else if (!isRecentsMode) {
                toggleRecentsMode()
            } else {
                closeOverlays()
            }
        } else if (i.hasCategory(Intent.CATEGORY_HOME) && !isFirstIntent && !hasTrailerReturn()) {
            showHome()
        }
        isFirstIntent = false
    }

    private var isFirstIntent = true

    /** Tela inicial: sempre a aba Descubra. */
    private fun showHome() {
        closeOverlays()
        isReorderMode = false
        reorderingPackage = null
        isRecentsMode = false
        refreshUtilityStyles()
        rebuildDock()
        contentScroll.scrollTo(0, 0)
        if (discoverItems.isEmpty()) {
            loadDiscover(reset = true)
        } else {
            showContentTab("discover")
        }
        dockContainer.post { dockContainer.getChildAt(0)?.requestFocus() }
    }

    /** Volta para uma aba de conteúdo reaproveitando o que já foi carregado. */
    private fun showContentTab(tab: String) {
        if (tab == "watch_later") {
            showWatchLaterTab()
            return
        }
        val items = if (tab == "trending") trendingItems else discoverItems
        if (items.isEmpty()) {
            if (tab == "trending") loadTrending(reset = true) else loadDiscover(reset = true)
            return
        }
        exitFootballChrome()
        activeTab = tab
        previousContentTab = tab
        refreshNavPills()
        renderFlamengoWidget()
        sectionTitle.text = if (tab == "trending") "EM ALTA (PT-BR)" else "DESCUBRA"
        renderMediaList(items, true, tab, null)
    }

    override fun onResume() {
        super.onResume()
        val restored = restoreAfterTrailer()
        if (!restored && !isLoadingMedia && activeTab != "football" && discoverItems.isEmpty() && trendingItems.isEmpty() && activeTab != "watch_later") {
            showHome()
        }
        weatherJob?.cancel()
        weatherJob = lifecycleScope.launch {
            while (isActive) {
                loadWeather()
                delay(10 * 60 * 1000L)
            }
        }
        loadFootballMatches(openGrid = activeTab == "football")
        startFlamengoSmartPolling()
        if (isRecentsMode) {
            renderRecentsCarousel(focusFirst = false)
        }
    }

    override fun onPause() {
        super.onPause()
        flamengoPollingJob?.cancel()
        weatherJob?.cancel()
        stopVoiceListening(hideBanner = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        micPulseJob?.cancel()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
            // ignora
        }
        speechRecognizer = null
    }

    private fun bindViews() {
        bgBaseGradient = findViewById(R.id.bgBaseGradient)
        bgBlurView = findViewById(R.id.bgBlurView)
        bgScrim = findViewById(R.id.bgScrim)

        btnDiscover = findViewById(R.id.btnDiscover)
        btnTrending = findViewById(R.id.btnTrending)
        btnWatchLater = findViewById(R.id.btnWatchLater)
        watchLaterIcon = findViewById(R.id.watchLaterIcon)
        watchLaterLabel = findViewById(R.id.watchLaterLabel)
        utilitiesBar = findViewById(R.id.utilitiesBar)

        weatherTemp = findViewById(R.id.weatherTemp)
        weatherCondition = findViewById(R.id.weatherCondition)
        weatherMeta = findViewById(R.id.weatherMeta)
        flamengoHost = findViewById(R.id.flamengoHost)

        sectionTitle = findViewById(R.id.sectionTitle)
        sectionSubtitle = findViewById(R.id.sectionSubtitle)
        contentScroll = findViewById(R.id.contentScroll)
        // Recorta nos próprios limites: a fileira seguinte não aparece atrás dos apps
        contentScroll.outlineProvider = ViewOutlineProvider.BOUNDS
        contentScroll.clipToOutline = true
        contentContainer = findViewById(R.id.contentContainer)
        footballScroll = findViewById(R.id.footballScroll)
        footballGrid = findViewById(R.id.footballGrid)

        dockSection = findViewById(R.id.dockSection)
        dockLabel = findViewById(R.id.dockLabel)
        dockHint = findViewById(R.id.dockHint)
        dockScroll = findViewById(R.id.dockScroll)
        dockContainer = findViewById(R.id.dockContainer)

        voiceBanner = findViewById(R.id.voiceBanner)
        voiceDot = findViewById(R.id.voiceDot)
        voiceStatusText = findViewById(R.id.voiceStatusText)

        appsDrawerOverlay = findViewById(R.id.appsDrawerOverlay)
        hdmiBarOverlay = findViewById(R.id.hdmiBarOverlay)
    }

    // ------------------------------------------------------------------
    // FUNDO TEAL / VERDE / AZUL ESCURO + BLUR DINÂMICO
    // ------------------------------------------------------------------

    private fun setupBackgroundTheme() {
        window.setBackgroundDrawable(ColorDrawable(Color.parseColor("#06181C")))

        bgBaseGradient.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#0B3B3F"), // teal profundo
                Color.parseColor("#07262E"), // verde-azulado escuro
                Color.parseColor("#061722")  // azul noturno
            )
        )

        bgScrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#55061B20"),
                Color.parseColor("#7A061A22"),
                Color.parseColor("#CC05131B")
            )
        )
    }

    private fun updateBlurredBackground(posterUrl: String) {
        if (posterUrl.isBlank()) return
        bgRequestedUrl = posterUrl
        val cached = TvImageCache.blurs.get(posterUrl)
        if (cached != null) {
            bgBlurView.setImageBitmap(cached)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val src = TvImageCache.posters.get(posterUrl)
                ?: TvImageCache.fetchBitmap(posterUrl, maxSidePx = 360)?.also {
                    TvImageCache.posters.put(posterUrl, it)
                }
                ?: return@launch
            val blurred = makeBlurred(src)
            TvImageCache.blurs.put(posterUrl, blurred)
            withContext(Dispatchers.Main) {
                if (bgRequestedUrl == posterUrl) {
                    bgBlurView.setImageBitmap(blurred)
                }
            }
        }
    }

    private fun makeBlurred(src: Bitmap): Bitmap {
        val w = 64
        val h = (64f * src.height / src.width.coerceAtLeast(1)).toInt().coerceIn(36, 128)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val a = IntArray(w * h)
        small.getPixels(a, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        val b = IntArray(w * h)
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
                var sa = 0; var sr = 0; var sg = 0; var sb = 0; var n = 0
                for (k in -r..r) {
                    val j = (i + k).coerceIn(0, len - 1)
                    val p = src[if (horizontal) line * w + j else j * w + line]
                    sa += p ushr 24
                    sr += (p shr 16) and 0xFF
                    sg += (p shr 8) and 0xFF
                    sb += p and 0xFF
                    n++
                }
                dst[if (horizontal) line * w + i else i * w + line] =
                    ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
            }
        }
    }

    // ------------------------------------------------------------------
    // NAVEGAÇÃO SUPERIOR (DESCUBRA | EM ALTA | ASSISTIR DEPOIS)
    // ------------------------------------------------------------------

    private fun setupTopNavigation() {
        btnDiscover.setOnFocusChangeListener { _, _ -> refreshNavPills() }
        btnTrending.setOnFocusChangeListener { _, _ -> refreshNavPills() }
        btnWatchLater.setOnFocusChangeListener { _, _ -> refreshNavPills() }

        btnDiscover.setOnClickListener {
            closeOverlays()
            showContentTab("discover")
        }
        btnDiscover.setOnLongClickListener {
            closeOverlays()
            loadNewTitles("discover")
            true
        }
        btnTrending.setOnClickListener {
            closeOverlays()
            showContentTab("trending")
        }
        btnTrending.setOnLongClickListener {
            closeOverlays()
            loadNewTitles("trending")
            true
        }
        btnWatchLater.setOnClickListener {
            closeOverlays()
            showWatchLaterTab()
        }

        refreshNavPills()
    }

    // Sem fundo; só um destaque discreto no botão que está com o cursor
    private fun makeNavPillBackground(active: Boolean, focused: Boolean): Drawable =
        GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(Color.parseColor(if (focused) "#26FFFFFF" else "#00000000"))
        }

    private fun applyButtonPill(btn: Button, active: Boolean) {
        val focused = btn.isFocused
        btn.stateListAnimator = null
        val kind = if (btn === btnDiscover) "compass" else "trending"
        val ic = BrandLogos.makeIcon(this, kind, 16, if (focused || active) "#FFFFFF" else "#B4CCD0")
        ic.setBounds(0, 0, dp(16), dp(16))
        btn.setCompoundDrawablesRelative(ic, null, null, null)
        btn.compoundDrawablePadding = dp(6)
        btn.background = makeNavPillBackground(active, focused)
        btn.typeface = Typeface.create(Typeface.DEFAULT, if (active || focused) Typeface.BOLD else Typeface.NORMAL)
        btn.setTextColor(Color.parseColor(if (focused || active) "#FFFFFF" else "#B4CCD0"))
        val s = if (focused) 1.04f else 1.0f
        btn.animate().scaleX(s).scaleY(s).setDuration(100).start()
    }

    private fun refreshNavPills() {
        applyButtonPill(btnDiscover, activeTab == "discover")
        applyButtonPill(btnTrending, activeTab == "trending")

        val wlActive = activeTab == "watch_later"
        val wlFocused = btnWatchLater.isFocused
        btnWatchLater.background = makeNavPillBackground(wlActive, wlFocused)
        val wlColor = if (wlActive || wlFocused) "#FFFFFF" else "#B4CCD0"
        watchLaterLabel.setTextColor(Color.parseColor(wlColor))
        watchLaterLabel.typeface = Typeface.create(Typeface.DEFAULT, if (wlActive || wlFocused) Typeface.BOLD else Typeface.NORMAL)
        watchLaterIcon.setImageDrawable(
            BrandLogos.makeIcon(
                this,
                "bookmark_clock",
                sizeDp = 14,
                colorHex = if (wlActive || wlFocused) "#60A5FA" else "#B4CCD0"
            )
        )
        val s = if (wlFocused) 1.04f else 1.0f
        btnWatchLater.animate().scaleX(s).scaleY(s).setDuration(100).start()

        refreshUtilityStyles()
    }

    // ------------------------------------------------------------------
    // BARRA DE UTILIDADES MODERNA (BOLA, MIC, RECENTS, CACHE, WIFI, HDMI, CONFIG)
    // ------------------------------------------------------------------

    private fun setupUtilityBar() {
        utilitiesBar.removeAllViews()
        utilityViews.clear()
        utilityIcons.clear()

        val items = listOf(
            "football" to "Futebol",
            "mic" to "Comando de voz",
            "config" to "Configurações"
        )

        items.forEachIndexed { idx, (kind, desc) ->
            val container = FrameLayout(this).apply {
                contentDescription = desc
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                    if (idx < items.lastIndex) marginEnd = dp(4)
                }
            }
            val icon = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(BrandLogos.makeIcon(this@MainActivity, kind, 19, "#E2F1F3"))
            }
            container.addView(icon)

            container.setOnFocusChangeListener { v, hasFocus ->
                refreshUtilityStyles()
                val s = if (hasFocus) 1.08f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(100).start()
            }
            container.setOnClickListener {
                when (kind) {
                    "football" -> toggleFootballView()
                    "mic" -> triggerVoiceCommand()
                    "config" -> showToolsMenu()
                }
            }

            utilityViews[kind] = container
            utilityIcons[kind] = icon
            utilitiesBar.addView(container)
        }
        utilitiesBar.setPadding(dp(8), dp(3), dp(8), dp(3))
        utilitiesBar.background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(Color.TRANSPARENT)
        }
        refreshUtilityStyles()
    }

    private fun refreshUtilityStyles() {
        utilityViews.forEach { (kind, view) ->
            val focused = view.isFocused
            val active = when (kind) {
                "football" -> activeTab == "football"
                "mic" -> isListeningVoice
                "recents" -> isRecentsMode
                "hdmi" -> hdmiBarOverlay.visibility == View.VISIBLE
                else -> false
            }
            val isMicListening = kind == "mic" && isListeningVoice
            val strokeColor = when {
                isMicListening -> "#EF4444"
                focused -> "#00000000"
                active -> "#00000000"
                else -> "#00000000"
            }
            val fillColor = when {
                isMicListening -> "#44EF4444"
                focused -> "#26FFFFFF"
                active -> "#00000000"
                else -> "#00000000"
            }
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(fillColor))
                if (focused || active) {
                    setStroke(dp(1), Color.parseColor(strokeColor))
                }
            }
            val iconColor = when {
                isMicListening -> "#FCA5A5"
                active || focused -> "#FFFFFF"
                else -> "#D5E8EB"
            }
            utilityIcons[kind]?.setImageDrawable(BrandLogos.makeIcon(this, kind, 19, iconColor))
        }
    }

    private fun clearAppCache() {
        lifecycleScope.launch(Dispatchers.IO) {
            val freedBytes = try {
                val sizeBefore = dirSize(cacheDir)
                deleteChildren(cacheDir)
                val sizeAfter = dirSize(cacheDir)
                (sizeBefore - sizeAfter).coerceAtLeast(0L)
            } catch (_: Exception) {
                0L
            }
            withContext(Dispatchers.Main) {
                TvImageCache.clearAll()
                val label = when {
                    freedBytes >= 1024L * 1024L -> String.format(Locale.US, "Cache limpo (%.1f MB)", freedBytes / (1024f * 1024f))
                    freedBytes >= 1024L -> "Cache limpo (${freedBytes / 1024L} KB)"
                    else -> "Cache de imagens e memória aliviado"
                }
                showToast(label)
            }
        }
    }

    private fun dirSize(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }

    private fun deleteChildren(dir: File?) {
        dir?.listFiles()?.forEach { child ->
            if (child.isDirectory) deleteChildren(child)
            child.delete()
        }
    }

    // ------------------------------------------------------------------
    // WIDGET DE CLIMA (SEM DUPLICAÇÃO DO RELÓGIO)
    // ------------------------------------------------------------------

    private fun showCachedWeather() {
        applyWeatherSnapshot(WeatherClient.getCached(prefs))
    }

    private fun loadWeather() {
        lifecycleScope.launch {
            val snapshot = WeatherClient.fetchAltosWeather(prefs)
            applyWeatherSnapshot(snapshot)
        }
    }

    private fun applyWeatherSnapshot(snapshot: WeatherSnapshot) {
        val c = snapshot.condition
        val icon = when {
            c.contains("Chuv") || c == "Garoa" || c == "Tempestade" -> "🌧"
            c.contains("Nublado") || c == "Neblina" -> "☁"
            else -> "☀"
        }
        weatherTemp.text = snapshot.tempC?.let { "$icon ${it}°C" } ?: "--°C"
        weatherCondition.text = snapshot.condition
        weatherMeta.text = snapshot.dateLocation
    }

    // ------------------------------------------------------------------
    // WIDGET COMPACTO E TRANSPARENTE DO FLAMENGO
    // ------------------------------------------------------------------

    private fun setupFlamengoWidget() {
        flamengoHost.removeAllViews()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(10), dp(5), dp(10), dp(6))
            isFocusable = false
            isClickable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            visibility = View.GONE
        }

        val leagueText = TextView(this).apply {
            textSize = 8.5f
            setTextColor(Color.parseColor("#B8D8D8"))
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
            maxLines = 1
            gravity = Gravity.END
            setPadding(0, 0, 0, dp(2))
        }

        fun makeLogo() = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        fun makeName(alignStart: Boolean) = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.WHITE)
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
            maxLines = 1
            maxWidth = dp(76)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(4), 0, dp(4), 0)
            gravity = if (alignStart) Gravity.START else Gravity.END
        }

        val homeLogo = makeLogo()
        val awayLogo = makeLogo()
        val homeName = makeName(true)
        val awayName = makeName(false)
        val centerText = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
            gravity = Gravity.CENTER
            minWidth = dp(24)
            setPadding(dp(3), 0, dp(3), 0)
        }

        val scoreRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(homeLogo)
            addView(homeName)
            addView(centerText)
            addView(awayName)
            addView(awayLogo)
        }

        val metaText = TextView(this).apply {
            textSize = 9.2f
            setTextColor(Color.parseColor("#DCEEEF"))
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
            maxLines = 1
        }
        val badgesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, 0, 0)
        }
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
            addView(metaText)
            addView(badgesRow)
        }

        card.addView(leagueText)
        card.addView(scoreRow)
        card.addView(bottomRow)
        flamengoHost.addView(card)

        flamengoCard = card
        flamengoLeagueText = leagueText
        flamengoHomeLogo = homeLogo
        flamengoAwayLogo = awayLogo
        flamengoHomeName = homeName
        flamengoAwayName = awayName
        flamengoCenterText = centerText
        flamengoMetaText = metaText
        flamengoBadgeRow = badgesRow

        prefs.getString("flamengo_live_cache", null)?.let { cached ->
            currentFlamengoLive = FootballRepository.parseFlamengoLiveJson(cached)
        }
        renderFlamengoWidget()
    }

    private fun renderFlamengoWidget() {
        val card = flamengoCard ?: return
        // Dados da API com mais de 3h após o jogo são antigos: usa o jogos.json
        val live = currentFlamengoLive?.takeIf { l ->
            l.timestampMs == null || System.currentTimeMillis() - l.timestampMs < 3 * 60 * 60 * 1000L
        }
        val matchedJson = FootballRepository.findMatchingFlamengoJson(footballMatches, live)
        val fallbackJson = if (live == null) matchedJson else null

        if (live == null && fallbackJson == null) {
            flamengoLeagueText?.text = "FLAMENGO"
            flamengoHomeName?.text = "FLA"
            flamengoAwayName?.text = ""
            flamengoCenterText?.text = ""
            flamengoAwayLogo?.visibility = View.INVISIBLE
            flamengoMetaText?.text = "Sem jogo agendado no momento"
            flamengoBadgeRow?.removeAllViews()
            bindClubLogo(FootballRepository.FLAMENGO_LOGO_URL, "Flamengo", flamengoHomeLogo, sizeDp = 20)
            card.visibility = View.VISIBLE
            return
        }

        val homeName = live?.homeName ?: fallbackJson?.home ?: "Flamengo"
        val awayName = live?.awayName ?: fallbackJson?.away ?: ""
        val homeLogoUrl = live?.homeLogo?.takeIf { it.isNotBlank() } ?: fallbackJson?.homeLogo.orEmpty()
        val awayLogoUrl = live?.awayLogo?.takeIf { it.isNotBlank() } ?: fallbackJson?.awayLogo.orEmpty()

        val rawLeague = live?.leagueName?.takeIf { it.isNotBlank() }
            ?: matchedJson?.league?.takeIf { it.isNotBlank() }
            ?: "Flamengo"
        val leagueInfo = BrandLogos.resolveLeague(rawLeague, matchedJson?.flag.orEmpty())
        flamengoLeagueText?.text = if (leagueInfo.country.isNotBlank()) {
            "${leagueInfo.displayName.uppercase(Locale("pt", "BR"))} • ${leagueInfo.country.uppercase(Locale("pt", "BR"))}"
        } else {
            leagueInfo.displayName.uppercase(Locale("pt", "BR"))
        }

        val showScore = live != null && (live.isLive || live.isFinished) &&
            live.homeGoals != null && live.awayGoals != null

        flamengoHomeName?.text = FootballRepository.normName(homeName).take(3).uppercase()
        flamengoAwayName?.text = FootballRepository.normName(awayName).take(3).uppercase()
        if (live?.isLive == true) flamengoLeagueText?.append(" • AO VIVO ${live.elapsed ?: ""}'")
        flamengoCenterText?.text = if (showScore) "${live?.homeGoals} × ${live?.awayGoals}" else "×"

        val statusOrDate = when {
            live != null && live.isLive -> "● AO VIVO " + (live.elapsed?.let { "${it}'" } ?: live.statusShort)
            live != null && live.isFinished -> "Encerrado"
            live?.timestampMs != null -> FootballRepository.formatKickoff(live.timestampMs)
            matchedJson != null -> listOf(matchedJson.date, matchedJson.time).filter { it.isNotBlank() }.joinToString(" • ")
            else -> ""
        }
        val next = footballMatches.firstOrNull {
            FootballRepository.isFlamengoMatch(it) && it.stableKey != matchedJson?.stableKey &&
                FootballRepository.statusByTime(it) == null && !FootballRepository.isPastMatch(it)
        }
        flamengoMetaText?.text = if (next != null) "Próx: ${next.home} × ${next.away} • ${next.date} ${next.time}" else statusOrDate
        flamengoMetaText?.setTextColor(
            Color.parseColor(if (live != null && live.isLive) "#FCA5A5" else "#DCEEEF")
        )

        val badges = flamengoBadgeRow
        badges?.removeAllViews()
        val channels = matchedJson?.channels?.filter { it.isNotBlank() }.orEmpty()
        if (channels.isNotEmpty()) {
            channels.take(2).forEach { badges?.addView(BrandLogos.createChannelLogoView(this, it, compact = true)) }
        } else {
            badges?.addView(BrandLogos.createChannelLogoView(this, "A confirmar", compact = true))
        }

        bindClubLogo(homeLogoUrl, homeName, flamengoHomeLogo, sizeDp = 20)
        bindClubLogo(awayLogoUrl, awayName, flamengoAwayLogo, sizeDp = 20)
        card.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------------
    // FUTEBOL (DADOS, ESCUDOS, LOGOS DE LIGAS E EMISSORAS)
    // ------------------------------------------------------------------

    private fun toggleFootballView() {
        closeOverlays()
        if (activeTab == "football") {
            showContentTab(previousContentTab)
            rebuildDock()
            return
        }
        previousContentTab = activeTab
        activeTab = "football"
        isRecentsMode = false
        isReorderMode = false
        refreshNavPills()
        renderFlamengoWidget()
        dockSection.visibility = View.GONE
        contentScroll.visibility = View.GONE
        footballScroll.visibility = View.VISIBLE

        if (footballMatches.isNotEmpty()) {
            renderFootballGrid()
            footballGrid.post { footballGrid.getChildAt(0)?.requestFocus() }
        } else {
            sectionTitle.text = "FUTEBOL"
            sectionSubtitle.visibility = View.GONE
        }
        loadFootballMatches(openGrid = true)
        Iptv.load(this) { runOnUiThread { if (activeTab == "football") renderFootballGrid() } }
    }

    private fun exitFootballChrome() {
        footballScroll.visibility = View.GONE
        contentScroll.visibility = View.VISIBLE
        dockSection.visibility = View.VISIBLE
    }

    private fun loadFootballMatches(openGrid: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            var loadedRaw: String? = null
            try {
                val raw = TvImageCache.fetchText(FootballRepository.MATCHES_URL, timeoutMs = 8000)
                prefs.edit().putString("cached_jogos_json", raw).apply()
                loadedRaw = raw
            } catch (_: Exception) {
                loadedRaw = prefs.getString("cached_jogos_json", null)
            }

            if (loadedRaw.isNullOrBlank()) {
                if (openGrid) {
                    withContext(Dispatchers.Main) {
                        if (activeTab == "football") {
                            renderFootballEmpty("Sem conexão para carregar os jogos de hoje.")
                        }
                    }
                }
                return@launch
            }

            val parsed = try {
                FootballRepository.parseJogosJson(loadedRaw)
            } catch (_: Exception) {
                emptyList()
            }

            withContext(Dispatchers.Main) {
                footballMatches.clear()
                footballMatches.addAll(parsed)
                if (openGrid && activeTab == "football") {
                    renderFootballGrid()
                    refreshOtherFixturesIfNeeded(force = false)
                } else {
                    renderFlamengoWidget()
                }
            }
        }
    }

    private fun hasUnfinishedStartedOtherMatch(): Boolean =
        footballMatches.any { m ->
            if (FootballRepository.isFlamengoMatch(m)) return@any false
            if (FootballRepository.isMatchToday(m) == false) return@any false
            if (FootballRepository.statusByTime(m) == null) return@any false
            val f = FootballRepository.findMatchingFixture(m, cachedFixtures)
            f == null || !f.isFinished
        }

    private fun performFixturesFetch(now: Long, dayKey: String) {
        if (!isFetchingFixtures.compareAndSet(false, true)) return
        try {
            val fresh = FootballRepository.fetchFlamengoFromApi(
                prefs = prefs,
                apiFootballKey = apiFootballKey,
                dayKey = dayKey,
                nowMs = now
            )
            val updatedFixtures = FootballRepository.loadCachedFixtures(prefs)
            if (updatedFixtures.isEmpty()) {
                prefs.edit().putLong("fixtures_empty_retry_after", now + 10 * 60 * 1000L).apply()
            } else {
                prefs.edit().remove("fixtures_empty_retry_after").apply()
            }
            val fixturesChanged = updatedFixtures != cachedFixtures
            if (fixturesChanged) {
                cachedFixtures = updatedFixtures
            }
            if (fresh != null) {
                currentFlamengoLive = fresh
                prefs.edit().putString("flamengo_live_cache", fresh.toJson()).apply()
            }
            if (fresh != null || fixturesChanged) {
                runOnUiThread {
                    renderFlamengoWidget()
                    if (activeTab == "football" && fixturesChanged) {
                        renderFootballGrid()
                    }
                }
            }
        } finally {
            isFetchingFixtures.set(false)
        }
    }

    /** Atualiza placares dos outros jogos ao abrir a aba Futebol (evita esperar até 12h sem jogo do Flamengo). */
    private fun refreshOtherFixturesIfNeeded(force: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val dayKey = FootballRepository.todayKeyBr(now)
            val lastFetch = prefs.getLong("flamengo_api_last_fetch", 0L)
            val retryAfter = prefs.getLong("fixtures_empty_retry_after", 0L)

            val needInitial = cachedFixtures.isEmpty() && now >= retryAfter
            val needOthers = hasUnfinishedStartedOtherMatch() && (now - lastFetch) >= 5 * 60 * 1000L
            val forceAllowed = force && (now - lastFetch) >= 60 * 1000L

            if ((needInitial || needOthers || forceAllowed) && FootballRepository.quotaUsed(prefs) < FootballRepository.otherQuotaLimit(prefs)) {
                performFixturesFetch(now, dayKey)
            }
        }
    }

    private fun startFlamengoSmartPolling() {
        flamengoPollingJob?.cancel()
        flamengoPollingJob = lifecycleScope.launch(Dispatchers.IO) {
            while (isActive) {
                val now = System.currentTimeMillis()
                val dayKey = FootballRepository.todayKeyBr(now)
                val lastFetch = prefs.getLong("flamengo_api_last_fetch", 0L)
                val retryAfter = prefs.getLong("fixtures_empty_retry_after", 0L)

                val live = currentFlamengoLive
                val ts = live?.timestampMs
                val threeH = 3 * 60 * 60 * 1000L
                val isLiveMatch = live?.isLive == true
                val isFinished = live?.isFinished == true
                val nearKickoff = ts != null && kotlin.math.abs(ts - now) <= 30 * 60 * 1000L && !isFinished
                val soonBefore = ts != null && ts > now && (ts - now) <= threeH
                val recentAfter = ts != null && ts <= now && (now - ts) <= threeH
                val stale = ts != null && (now - ts) > threeH

                val minIntervalMs = when {
                    (isLiveMatch || (recentAfter && !isFinished)) ->
                        (if (FootballRepository.quotaUsed(prefs) < 80) 2 else 3) * 60 * 1000L
                    nearKickoff -> 5 * 60 * 1000L
                    (soonBefore || recentAfter) && isFinished -> 60 * 60 * 1000L
                    soonBefore || recentAfter -> 30 * 60 * 1000L
                    stale -> 30 * 60 * 1000L
                    else -> 12 * 60 * 60 * 1000L
                }

                // Ao atualizar sobre versão antiga, fixtures_day_cache está vazio: busca 1x imediatamente.
                val needsInitialFixtures = cachedFixtures.isEmpty() && now >= retryAfter
                if ((needsInitialFixtures || (now - lastFetch) >= minIntervalMs ||
                        dayKey != FootballRepository.todayKeyBr(lastFetch)) && FootballRepository.quotaUsed(prefs) < 99) {
                    performFixturesFetch(now, dayKey)
                }
                delay(60_000L)
            }
        }
    }

    private fun renderFootballEmpty(message: String) {
        footballGrid.removeAllViews()
        sectionTitle.text = "FUTEBOL"
        sectionSubtitle.visibility = View.GONE
        footballGrid.columnCount = 1
        footballGrid.addView(TextView(this).apply {
            text = message
            isFocusable = true
            post { requestFocus() }
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 14f
            setPadding(dp(12), dp(24), dp(12), dp(12))
        })
    }

    private fun renderFootballGrid() {
        activeTab = "football"
        val hadFocus = footballGrid.hasFocus()
        val firstRender = footballGrid.childCount == 0
        refreshNavPills()
        renderFlamengoWidget()
        dockSection.visibility = View.GONE
        contentScroll.visibility = View.GONE
        footballScroll.visibility = View.VISIBLE

        if (footballMatches.isEmpty()) {
            renderFootballEmpty("Nenhum jogo disponível no momento.")
            return
        }

        // Só os jogos de hoje e os de ontem (já encerrados), para a aba ficar leve
        val todayList = footballMatches
            .filter { FootballRepository.isMatchToday(it) != false }
            .sortedBy { FootballRepository.sortKey(it) }
        val yesterday = footballMatches
            .filter { FootballRepository.isYesterday(it) }
            .sortedBy { FootballRepository.sortKey(it) }
        sectionSubtitle.visibility = View.GONE
        if (todayList.isEmpty() && yesterday.isEmpty()) {
            renderFootballEmpty("Nenhum jogo hoje nem ontem.")
            return
        }
        sectionTitle.text = "JOGOS DE HOJE (${todayList.size})"
        val showDate = false
        val ordered = todayList + yesterday
        val focusedKey = footballGrid.focusedChild?.tag
        val matchedFla = FootballRepository.findMatchingFlamengoJson(footballMatches, currentFlamengoLive)

        footballGrid.removeAllViews()

        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val cols = when {
            widthDp >= 900f -> 4
            widthDp >= 640f -> 2
            else -> 1
        }
        footballGrid.columnCount = cols
        val gap = dp(12)
        // Desconta paddings laterais de rootContainer (56dp) e footballGrid (12dp) + margens internas
        val availPx = (dm.widthPixels - dp(68)).coerceAtLeast(dp(300))
        val cardW = ((availPx - gap * cols) / cols).coerceAtLeast(dp(200))

        ordered.forEach { match ->
            val isFla = FootballRepository.isFlamengoMatch(match)
            val live = if (isFla && matchedFla != null && match.stableKey == matchedFla.stableKey) currentFlamengoLive else null
            var fixture = FootballRepository.findMatchingFixture(match, cachedFixtures)
            val id = live?.fixtureId
            if (live != null && id != null) {
                fixture = FixtureSnapshot(id, live.homeName, live.awayName, live.homeGoals, live.awayGoals,
                    live.statusShort, live.elapsed, live.timestampMs)
            }
            val card = buildFootballCard(match, live, fixture, isFla, cardW, gap, showDate || match in yesterday)
            card.tag = match.stableKey
            footballGrid.addView(card)
        }

        if (hadFocus || firstRender) footballGrid.post {
            (footballGrid.findViewWithTag<View>(focusedKey) ?: footballGrid.getChildAt(0))?.requestFocus()
        }
    }

    private fun makeMatchCardBg(isFla: Boolean, focused: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor(if (focused) "#F22563EB" else if (isFla) "#D9111F3D" else "#D90B242B"),
                Color.parseColor(if (focused) "#F21E3A8A" else if (isFla) "#D90B152B" else "#D9081921")
            )
        ).apply {
            cornerRadius = dp(16).toFloat()
            val strokeW = if (focused) dp(2) else dp(1)
            val strokeColor = when {
                focused -> "#60A5FA"
                isFla -> "#883B82F6"
                else -> "#2EFFFFFF"
            }
            setStroke(strokeW, Color.parseColor(strokeColor))
        }

    private fun buildFootballCard(
        match: FootballMatch,
        live: FlamengoLiveState?,
        fixture: FixtureSnapshot?,
        isFla: Boolean,
        cardW: Int,
        gap: Int,
        showDate: Boolean
    ): View {
        val radiusPx = dp(16).toFloat()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            background = makeMatchCardBg(isFla, focused = false)
            layoutParams = GridLayout.LayoutParams().apply {
                width = cardW
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
            }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = makeMatchCardBg(isFla, focused = hasFocus)
                val s = if (hasFocus) 1.035f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(110).start()
            }
        }

        // Topo esquerdo: logo oficial da liga + nome/país
        val leagueInfo = BrandLogos.resolveLeague(match.league, match.flag)
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val leagueLogoView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginEnd = dp(8)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            val fallback = BrandLogos.makeLeagueFallbackDrawable(this@MainActivity, leagueInfo, 22)
            setImageDrawable(fallback)
            val leagueUrl = match.leagueLogo.ifBlank { live?.leagueLogo.orEmpty() }.ifBlank { leagueInfo.logoUrl }
            if (leagueUrl.isNotBlank()) {
                bindRemoteImage(leagueUrl, this, maxSidePx = 128)
            }
        }
        val leagueTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = leagueInfo.displayName
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
            })
            val sub = buildString {
                if (leagueInfo.country.isNotBlank()) append(leagueInfo.country)
                if (showDate && match.date.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(match.date)
                }
            }
            if (sub.isNotBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = sub
                    setTextColor(Color.parseColor("#9CC2C7"))
                    textSize = 9.5f
                    maxLines = 1
                    includeFontPadding = false
                })
            }
        }
        headerRow.addView(leagueLogoView)
        headerRow.addView(leagueTextCol)
        if (isFla) {
            headerRow.addView(TextView(this).apply {
                text = "MENGO"
                textSize = 8.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.parseColor("#FCA5A5"))
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    setColor(Color.parseColor("#33EF4444"))
                }
            })
        }
        card.addView(headerRow)

        // Linha divisória sutil
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
            setBackgroundColor(Color.parseColor("#18FFFFFF"))
        })

        // Centro: escudos reais dos clubes + horário ou placar/status ao vivo/final
        val fixtureReversed = fixture != null && FootballRepository.isFixtureReversed(match, fixture)
        val fixtureHomeGoals = if (fixtureReversed) fixture?.awayGoals else fixture?.homeGoals
        val fixtureAwayGoals = if (fixtureReversed) fixture?.homeGoals else fixture?.awayGoals
        // Guarda o placar final: o cache da API é trocado no dia seguinte
        val scoreKey = "final_${match.stableKey}"
        if (fixture?.isFinished == true && fixtureHomeGoals != null && fixtureAwayGoals != null) {
            prefs.edit().putString(scoreKey, "$fixtureHomeGoals × $fixtureAwayGoals").apply()
        }
        val savedScore = prefs.getString(scoreKey, null)
            ?: match.score?.replace("-", "×")?.takeIf { FootballRepository.statusByTime(match) == "ENCERRADO" }

        val showOtherScore = fixture != null && (fixture.isLive || fixture.isFinished) &&
            fixtureHomeGoals != null && fixtureAwayGoals != null
        val centerMain = when {
            showOtherScore -> "$fixtureHomeGoals × $fixtureAwayGoals"
            else -> savedScore ?: match.time.ifBlank { "--:--" }
        }
        val statusText = when {
            live != null && live.isLive -> "● AO VIVO " + (live.elapsed?.let { "${it}'" } ?: live.statusShort)
            live != null && live.isFinished -> "ENCERRADO"
            fixture != null && fixture.isLive -> "● AO VIVO " + (fixture.elapsed?.let { "${it}'" } ?: fixture.statusShort)
            fixture != null && fixture.isFinished -> "ENCERRADO"
            else -> FootballRepository.statusByTime(match) ?: if (!showDate) match.date else ""
        }

        fun makeTeamBox(teamName: String, logoUrl: String): LinearLayout {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val crest = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            bindClubLogo(logoUrl, teamName, crest, sizeDp = 36)
            val label = TextView(this).apply {
                text = teamName
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 2
                setLines(2)
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(6), dp(2), 0)
            }
            box.addView(crest)
            box.addView(label)
            return box
        }

        val homeLogoFallback = if (live != null && FootballRepository.normName(live.homeName).contains("flamengo")) live.homeLogo else ""
        val awayLogoFallback = if (live != null && FootballRepository.normName(live.awayName).contains("flamengo")) live.awayLogo else ""

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(18)
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            addView(TextView(this@MainActivity).apply {
                text = centerMain
                setTextColor(Color.WHITE)
                textSize = 17f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                minWidth = dp(58)
            })
            if (statusText.isNotBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = statusText
                    setTextColor(
                        Color.parseColor(
                            when {
                                (live != null && live.isLive) || (fixture != null && fixture.isLive) -> "#FCA5A5"
                                (live != null && live.isFinished) || (fixture != null && fixture.isFinished) -> "#94A3B8"
                                else -> "#7DD3C8"
                            }
                        )
                    )
                    textSize = 9.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                })
            }
        }

        val teamsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(makeTeamBox(match.home, match.homeLogo.ifBlank { homeLogoFallback }))
            addView(centerCol)
            addView(makeTeamBox(match.away, match.awayLogo.ifBlank { awayLogoFallback }))
        }
        card.addView(teamsRow)

        // Base: logos oficiais das emissoras/canais de transmissão
        val channelsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        val channels = match.channels.filter { it.isNotBlank() }
        if (channels.isEmpty()) {
            channelsRow.addView(BrandLogos.createChannelLogoView(this, "A confirmar"))
        } else {
            channels.take(3).forEach { channelsRow.addView(BrandLogos.createChannelLogoView(this, it)) }
        }
        card.addView(channelsRow)

        val canShowGoals = fixture != null && (fixture.isLive || fixture.isFinished)
        val finished = fixture?.isFinished == true ||
            (fixture?.isLive != true && FootballRepository.statusByTime(match) == "ENCERRADO")
        // O botão só aparece a partir de 15 minutos antes do jogo
        val open = !finished && (fixture?.isLive == true || FootballRepository.startsWithin(match, 15))
        val canWatch = match.hasYouTube && open
        val iptv = if (open) Iptv.find(match.channels) else emptyList()
        val expandable = canShowGoals || canWatch || match.highlightsUrl != null || iptv.isNotEmpty()
        val expanded = expandable && expandedMatchKey == match.stableKey

        if (expanded) {
            card.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    topMargin = dp(8); bottomMargin = dp(6)
                }
                setBackgroundColor(Color.parseColor("#18FFFFFF"))
            })
            if (canShowGoals && fixture != null) addGoals(card, match, fixture)
            val buttons = mutableListOf<TextView>()
            match.highlightsUrl?.let { url ->
                buttons.add(cardButton("▶ Melhores momentos") {
                    if (ExternalApps.openYouTube(this, match.copy(youtubeLiveUrl = url), useSmartTube) ==
                        ExternalApps.Result.FAILED
                    ) showToast("Não foi possível abrir o vídeo")
                })
            }
            // Um botão só; a fonte preferida é escolhida em Lista IPTV
            if (iptv.isNotEmpty() && (!canWatch || Iptv.preferIptv(this))) {
                buttons.add(cardButton("▶ Assistir") { Iptv.play(this, iptv) })
            } else if (canWatch) {
                buttons.add(cardButton("▶ Assistir") { openMatchYouTube(match) })
            }
            if (open && !canWatch && iptv.isEmpty()) {
                card.addView(TextView(this).apply {
                    text = Iptv.diagnose(match.channels)
                    setTextColor(Color.parseColor("#FCD34D"))
                    textSize = 10f
                })
            }
            card.id = View.generateViewId()
            buttons.forEachIndexed { i, btn ->
                btn.nextFocusUpId = if (i == 0) card.id else buttons[i - 1].id
                card.addView(btn)
            }
            buttons.firstOrNull()?.let { card.nextFocusDownId = it.id }
        }

        if (expandable) {
            card.setOnClickListener {
                expandedMatchKey = if (expanded) null else match.stableKey
                renderFootballGrid()
                footballGrid.post { footballGrid.findViewWithTag<View>(match.stableKey)?.requestFocus() }
            }
        } else if (FootballRepository.statusByTime(match) != null) {
            card.setOnClickListener {
                showToast("Buscando placar...")
                refreshOtherFixturesIfNeeded(force = true)
            }
        }

        return card
    }

    private fun cardButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        id = View.generateViewId()
        text = label
        setTextColor(Color.WHITE)
        textSize = 11f
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(6), dp(10), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
        isFocusable = true
        isFocusableInTouchMode = true
        background = makeListItemBg(false)
        setOnFocusChangeListener { v, f -> v.background = makeListItemBg(f) }
        setOnClickListener { onClick() }
    }

    /** Gols discretos: mandante à esquerda, visitante à direita. */
    private fun addGoals(card: LinearLayout, match: FootballMatch, fixture: FixtureSnapshot) {
        fun note(text: String) = card.addView(TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#9CC2C7"))
            textSize = 10f
            gravity = Gravity.CENTER
        })
        val total = (fixture.homeGoals ?: 0) + (fixture.awayGoals ?: 0)
        if (total == 0) return note("Sem gols")
        val key = "${fixture.fixtureId}:$total"
        val goals = goalsMemory[key]
        if (goals == null) {
            note("Carregando gols…")
            if (goalsLoading.add(key)) lifecycleScope.launch(Dispatchers.IO) {
                val loaded = FootballRepository.fetchGoalEvents(
                    prefs, apiFootballKey, fixture.fixtureId, fixture.isFinished, total
                )
                withContext(Dispatchers.Main) {
                    goalsMemory[key] = loaded ?: emptyList()
                    goalsLoading.remove(key)
                    if (activeTab == "football") renderFootballGrid()
                }
            }
            return
        }
        if (goals.isEmpty()) return note("Gols indisponíveis agora")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val (home, away) = goals.partition { FootballRepository.teamsMatch(match.home, it.teamName) }
        listOf(home to Gravity.START, away to Gravity.END).forEach { (side, align) ->
            row.addView(TextView(this).apply {
                text = side.joinToString("\n") {
                    val tag = when (it.detail.lowercase()) { "penalty" -> " (P)"; "own goal" -> " (GC)"; else -> "" }
                    "${it.formatMinute()} ${it.playerName}$tag"
                }
                gravity = align
                textSize = 10f
                setTextColor(Color.parseColor("#DCEEEF"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(row)
    }

    private fun openMatchYouTube(match: FootballMatch) {
        when (ExternalApps.openYouTube(this, match, useSmartTube)) {
            ExternalApps.Result.OPENED -> Unit
            ExternalApps.Result.APP_ONLY -> showToast("App escolhido não abriu; usando o padrão")
            ExternalApps.Result.FAILED -> showToast("Não foi possível abrir a transmissão no YouTube")
        }
    }

    private fun bindRemoteImage(url: String, target: ImageView, maxSidePx: Int = 128) {
        target.tag = url
        val cached = TvImageCache.logos.get(url)
        if (cached != null) {
            target.setImageBitmap(cached)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val bmp = TvImageCache.fetchBitmap(url, maxSidePx = maxSidePx) ?: return@launch
            TvImageCache.logos.put(url, bmp)
            withContext(Dispatchers.Main) {
                if (target.tag == url) {
                    target.setImageBitmap(bmp)
                }
            }
        }
    }

    private fun bindClubLogo(directUrl: String, teamName: String, target: ImageView?, sizeDp: Int) {
        val view = target ?: return
        if (teamName.isBlank() && directUrl.isBlank()) {
            view.visibility = View.INVISIBLE
            return
        }
        view.visibility = View.VISIBLE

        val preferredUrl = directUrl.ifBlank { FootballRepository.presetLogoFor(teamName).orEmpty() }
        if (preferredUrl.isNotBlank()) {
            view.tag = preferredUrl
            val cached = TvImageCache.logos.get(preferredUrl)
            if (cached != null) {
                view.setImageBitmap(cached)
                return
            }
            view.setImageBitmap(BrandLogos.makeShieldPlaceholder(this, sizeDp))
            lifecycleScope.launch(Dispatchers.IO) {
                val bmp = TvImageCache.fetchBitmap(preferredUrl, maxSidePx = 160)
                if (bmp != null) {
                    TvImageCache.logos.put(preferredUrl, bmp)
                    withContext(Dispatchers.Main) {
                        if (view.tag == preferredUrl) view.setImageBitmap(bmp)
                    }
                } else {
                    // Fallback para busca real caso a URL direta falhe
                    val resolved = FootballRepository.resolveBadgeUrl(prefs, apiFootballKey, teamName)
                    if (!resolved.isNullOrBlank() && resolved != preferredUrl) {
                        val fallbackBmp = TvImageCache.fetchBitmap(resolved, maxSidePx = 160) ?: return@launch
                        TvImageCache.logos.put(resolved, fallbackBmp)
                        withContext(Dispatchers.Main) {
                            if (view.tag == preferredUrl) view.setImageBitmap(fallbackBmp)
                        }
                    }
                }
            }
            return
        }

        val token = "club_${FootballRepository.normName(teamName)}"
        view.tag = token
        view.setImageBitmap(BrandLogos.makeShieldPlaceholder(this, sizeDp))
        lifecycleScope.launch(Dispatchers.IO) {
            val resolved = FootballRepository.resolveBadgeUrl(prefs, apiFootballKey, teamName) ?: return@launch
            val cached = TvImageCache.logos.get(resolved)
            val bmp = cached ?: TvImageCache.fetchBitmap(resolved, maxSidePx = 160)?.also {
                TvImageCache.logos.put(resolved, it)
            } ?: return@launch
            withContext(Dispatchers.Main) {
                if (view.tag == token) view.setImageBitmap(bmp)
            }
        }
    }

    // ------------------------------------------------------------------
    // FILMES, SÉRIES E "ASSISTIR DEPOIS"
    // ------------------------------------------------------------------

    private fun loadTrending(reset: Boolean = true) {
        exitFootballChrome()
        if (isLoadingMedia && activeTab == "trending" && !reset) return
        activeTab = "trending"
        previousContentTab = "trending"
        refreshNavPills()
        renderFlamengoWidget()
        sectionTitle.text = "EM ALTA (PT-BR)"
        sectionSubtitle.visibility = View.GONE

        val focusIndex: Int? = if (reset) null else (trendingItems.size - 1).coerceAtLeast(0)
        if (reset) {
            trendingPage = 1
            trendingItems.clear()
            rowPages.keys.removeAll { it.startsWith("trending_") }
        }
        isLoadingMedia = true
        lifecycleScope.launch {
            var errorMsg: String? = null
            try {
                val fetched = TmdbClient.fetchTrending(trendingPage)
                val existingIds = trendingItems.map { it.id }.toSet()
                val added = fetched.filter { it.id !in existingIds }
                trendingItems.addAll(added)
                if (!reset && added.isEmpty()) showToast("Sem mais títulos novos em Em Alta")
            } catch (e: Exception) {
                errorMsg = "Erro TMDB: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                isLoadingMedia = false
                if (activeTab == "trending") {
                    if (trendingItems.isEmpty() && errorMsg != null) {
                        contentContainer.removeAllViews()
                        addInfoCard(errorMsg)
                    } else {
                        renderMediaList(
                            items = trendingItems,
                            showLoadMore = trendingItems.isNotEmpty(),
                            mode = "trending",
                            focusIndex = focusIndex
                        )
                    }
                }
            }
        }
    }

    private fun loadDiscover(reset: Boolean = false, focusFirst: Boolean = false) {
        exitFootballChrome()
        if (isLoadingMedia && activeTab == "discover" && !reset) return
        activeTab = "discover"
        previousContentTab = "discover"
        refreshNavPills()
        renderFlamengoWidget()
        sectionTitle.text = "DESCUBRA"
        sectionSubtitle.visibility = View.GONE

        val focusIndex: Int? = when {
            focusFirst -> 0
            reset -> null
            else -> (discoverItems.size - 1).coerceAtLeast(0)
        }
        if (reset) {
            discoverPage = 1
            discoverItems.clear()
            rowPages.keys.removeAll { it.startsWith("discover_") }
        }
        isLoadingMedia = true
        lifecycleScope.launch {
            var errorMsg: String? = null
            try {
                val fetched = TmdbClient.fetchDiscover(discoverPage)
                val existingIds = discoverItems.map { it.id }.toSet()
                val added = fetched.filter { it.id !in existingIds }
                discoverItems.addAll(added)
                if (!reset && added.isEmpty()) showToast("Sem mais títulos novos em Descubra")
            } catch (e: Exception) {
                errorMsg = "Erro TMDB: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                isLoadingMedia = false
                if (activeTab == "discover") {
                    if (discoverItems.isEmpty() && errorMsg != null) {
                        contentContainer.removeAllViews()
                        addInfoCard(errorMsg)
                    } else {
                        renderMediaList(
                            items = discoverItems,
                            showLoadMore = discoverItems.isNotEmpty(),
                            mode = "discover",
                            focusIndex = focusIndex
                        )
                    }
                }
            }
        }
    }

    /** Segurar OK na aba: busca títulos que ainda não apareceram. */
    private fun loadNewTitles(tab: String) {
        if (isLoadingMedia) return
        isLoadingMedia = true
        showToast("Buscando novos títulos...")
        lifecycleScope.launch {
            try {
                val trending = tab == "trending"
                val items = if (trending) trendingItems else discoverItems
                val seen = prefs.getStringSet("seen_$tab", emptySet()).orEmpty().toMutableSet()
                seen.addAll(items.map { it.id })
                var page = prefs.getInt("page_$tab", 1)
                val fresh = mutableListOf<MediaItem>()
                var tries = 0
                while (fresh.size < 15 && tries < 8) {
                    tries++
                    page++
                    val got = if (trending) TmdbClient.fetchTrending(page) else TmdbClient.fetchDiscover(page)
                    if (got.isEmpty()) {
                        page = 0 // fim da lista ou falha: recomeça
                        break
                    }
                    fresh.addAll(got.filter { seen.add(it.id) })
                }
                val editor = prefs.edit().putInt("page_$tab", page)
                if (fresh.isEmpty()) {
                    editor.remove("seen_$tab").apply()
                    showToast("Nada novo agora. Segure OK novamente.")
                    return@launch
                }
                editor.putStringSet("seen_$tab", seen).apply()
                items.clear()
                items.addAll(fresh)
                rowPages.keys.removeAll { it.startsWith("${tab}_") }
                if (trending) trendingPage = page else discoverPage = page
                contentScroll.scrollTo(0, 0)
                showContentTab(tab)
                contentContainer.post { mediaCards().firstOrNull()?.requestFocus() }
            } finally {
                isLoadingMedia = false
            }
        }
    }

    /** Guarda a lista e o título antes do trailer, mesmo que a TV encerre o launcher. */
    private fun saveTrailerReturn(item: MediaItem) {
        val list = when (activeTab) {
            "trending" -> trendingItems.toList()
            "discover" -> discoverItems.toList()
            else -> emptyList()
        }
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONArray(listOf(it.id, it.title, it.genre, it.rating, it.posterUrl, it.mediaType, it.provider, it.imdbId)))
        }
        prefs.edit()
            .putString("return_tab", activeTab)
            .putString("return_id", item.id)
            .putString("return_list", arr.toString())
            .putLong("return_at", System.currentTimeMillis())
            .apply()
    }

    private fun hasTrailerReturn() =
        System.currentTimeMillis() - prefs.getLong("return_at", 0L) < 15 * 60 * 1000L

    private fun restoreAfterTrailer(): Boolean {
        if (!hasTrailerReturn()) return false
        prefs.edit().remove("return_at").apply()
        val tab = prefs.getString("return_tab", null) ?: return false
        val id = prefs.getString("return_id", null) ?: return false
        val items: List<MediaItem> = if (tab == "watch_later") {
            watchLaterStore.getAll()
        } else {
            val target = if (tab == "trending") trendingItems else discoverItems
            if (target.none { it.id == id }) {
                try {
                    val arr = JSONArray(prefs.getString("return_list", "[]"))
                    target.clear()
                    for (i in 0 until arr.length()) {
                        val a = arr.getJSONArray(i)
                        target.add(
                            MediaItem(
                                id = a.getString(0),
                                title = a.getString(1),
                                genre = a.getString(2),
                                rating = a.getString(3),
                                posterUrl = a.getString(4),
                                mediaType = a.getString(5),
                                provider = a.optString(6, ""),
                                imdbId = a.optString(7, "")
                            )
                        )
                    }
                } catch (_: Exception) {
                    return false
                }
            }
            target
        }
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return false
        closeOverlays()
        exitFootballChrome()
        activeTab = tab
        previousContentTab = tab
        refreshNavPills()
        sectionTitle.text = when (tab) {
            "trending" -> "EM ALTA (PT-BR)"
            "discover" -> "DESCUBRA"
            else -> "ASSISTIR DEPOIS (${items.size})"
        }
        renderMediaList(items, tab != "watch_later", tab, index)
        return true
    }

    private fun showWatchLaterTab() {
        exitFootballChrome()
        activeTab = "watch_later"
        previousContentTab = "watch_later"
        refreshNavPills()
        renderFlamengoWidget()

        val saved = watchLaterStore.getAll()
        sectionTitle.text = "ASSISTIR DEPOIS (${saved.size})"
        sectionSubtitle.visibility = View.GONE
        renderMediaList(items = saved, showLoadMore = false, mode = "watch_later", focusIndex = 0)
    }

    private fun renderMediaList(
        items: List<MediaItem>,
        showLoadMore: Boolean,
        mode: String,
        focusIndex: Int?
    ) {
        // Guarda a posição de cada fileira para não voltar ao início ao redesenhar
        val scrollPositions = mediaRows().associate { it.tag to it.scrollX }
        contentContainer.removeAllViews()
        if (items.isEmpty()) {
            val msg = if (mode == "watch_later") {
                "Sua lista 'Assistir Depois' está vazia.\nEm Descubra ou Em Alta, clique em um título e escolha ⊕ Assistir Depois."
            } else {
                "Sem indicações no momento. Verifique sua conexão."
            }
            addInfoCard(msg)
            return
        }

        items.firstOrNull()?.posterUrl?.takeIf { it.isNotBlank() }?.let { updateBlurredBackground(it) }

        val savedIds = watchLaterStore.getAll().map { it.id }.toSet()

        fun addRow(label: String?, rowItems: List<MediaItem>, tv: Boolean) {
        var labelView: View? = null
        if (label != null) {
            contentContainer.addView(TextView(this).apply {
                labelView = this
                text = label
                setTextColor(Color.parseColor("#CBDCE0"))
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(2), dp(2), 0, 0)
            })
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(6), dp(16), dp(6))
            clipChildren = false
            clipToPadding = false
        }
        val rowScroll = HorizontalScrollView(this).apply {
            tag = "row_${mode}_$tv"
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(row)
        }
        contentContainer.addView(rowScroll)

        rowItems.forEach { item ->
            val radiusPx = dp(14).toFloat()
            val card = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(118), dp(170)).apply {
                    rightMargin = dp(10)
                }
                tag = item.id
                isFocusable = true
                isFocusableInTouchMode = true
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                    }
                }
                setBackgroundColor(Color.parseColor("#11262C"))
                foreground = makeCardBorder(focused = false, radiusPx = radiusPx)
            }

            val posterView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                tag = item.posterUrl
            }
            card.addView(posterView)

            if (item.posterUrl.isNotEmpty()) {
                val cached = TvImageCache.posters.get(item.posterUrl)
                if (cached != null) {
                    posterView.setImageBitmap(cached)
                } else {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val bmp = TvImageCache.fetchBitmap(item.posterUrl, maxSidePx = 420) ?: return@launch
                        TvImageCache.posters.put(item.posterUrl, bmp)
                        withContext(Dispatchers.Main) {
                            if (posterView.tag == item.posterUrl) posterView.setImageBitmap(bmp)
                        }
                    }
                }
            }

            // Badge discreto no canto superior direito: salvo (nas abas principais) ou × (na aba Assistir Depois)
            if (mode == "watch_later") {
                val removePill = TextView(this).apply {
                    text = "×"
                    setTextColor(Color.parseColor("#E2F1F3"))
                    textSize = 13f
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#B807191E"))
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                        topMargin = dp(7)
                        rightMargin = dp(7)
                    }
                    setOnClickListener { showMediaActionDialog(item) }
                }
                card.addView(removePill)
            } else if (item.id in savedIds) {
                card.addView(ImageView(this).apply {
                    setImageDrawable(BrandLogos.makeIcon(this@MainActivity, "check_circle", 15, "#60A5FA"))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#B807191E"))
                    }
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                        topMargin = dp(7)
                        rightMargin = dp(7)
                    }
                })
            }

            card.contentDescription = item.title
            card.setOnFocusChangeListener { v, hasFocus ->
                (v as FrameLayout).foreground = makeCardBorder(focused = hasFocus, radiusPx = radiusPx)
                if (hasFocus) {
                    showHighlight(item)
                    if (item.posterUrl.isNotEmpty()) updateBlurredBackground(item.posterUrl)
                    contentScroll.post { contentScroll.smoothScrollTo(0, labelView?.top ?: 0) }
                }
                val s = if (hasFocus) 1.055f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            }

            card.setOnClickListener { showMediaActionDialog(item) }
            if (mode == "watch_later") {
                card.setOnLongClickListener {
                    showMediaActionDialog(item)
                    true
                }
                card.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_DOWN) {
                        showMediaActionDialog(item)
                        true
                    } else {
                        false
                    }
                }
            }

            row.addView(card)
        }

        if (showLoadMore) {
            val radiusPx = dp(14).toFloat()
            val moreCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(90), dp(170)).apply { rightMargin = dp(8) }
                isFocusable = true
                isFocusableInTouchMode = true
                background = GradientDrawable().apply {
                    cornerRadius = radiusPx
                    setColor(Color.parseColor("#18102A31"))
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = GradientDrawable().apply {
                        cornerRadius = radiusPx
                        setColor(Color.parseColor(if (hasFocus) "#333B82F6" else "#18102A31"))
                    }
                    if (hasFocus) contentScroll.post { contentScroll.smoothScrollTo(0, labelView?.top ?: 0) }
                    val s = if (hasFocus) 1.05f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(120).start()
                }
                // Fim da fileira: a seta para a direita não pula para a outra bandeja
                id = View.generateViewId()
                nextFocusRightId = id
                setOnClickListener { loadMore(mode, tv) }
                addView(TextView(this@MainActivity).apply {
                    text = "+"
                    setTextColor(Color.parseColor("#60A5FA"))
                    textSize = 26f
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Mais títulos"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    gravity = Gravity.CENTER
                })
            }
            row.addView(moreCard)
        }
        }

        if (mode == "watch_later") {
            addRow(null, items, tv = false)
        } else {
            val (series, movies) = items.partition { it.stremioType == "series" }
            if (movies.isNotEmpty()) addRow("FILMES", movies, tv = false)
            if (series.isNotEmpty()) addRow("SÉRIES", series, tv = true)
        }

        val focusId = focusIndex?.let { items.getOrNull(it)?.id }
        contentContainer.post {
            // Cada fileira ocupa a área inteira: a próxima só aparece ao descer
            if (mode != "watch_later") mediaRows().forEach { it.minimumHeight = contentScroll.height }
            mediaRows().forEach { it.scrollTo(scrollPositions[it.tag] ?: 0, 0) }
            if (focusId != null) contentContainer.findViewWithTag<View>(focusId)?.requestFocus()
        }
    }

    private fun showHighlight(item: MediaItem) {
        val type = if (item.stremioType == "series") "Série" else "Filme"
        val base = "$type • ${item.genre} • ★ ${item.rating}"
        fun show(provider: String) {
            sectionSubtitle.text = if (provider.isBlank()) base else "$base • $provider"
        }
        sectionTitle.text = item.title
        sectionSubtitle.visibility = View.VISIBLE
        sectionSubtitle.tag = item.id
        val known = item.provider.ifBlank { providerCache[item.id].orEmpty() }
        show(known)
        if (known.isBlank() && !providerCache.containsKey(item.id)) {
            lifecycleScope.launch {
                val provider = TmdbClient.fetchStreamingProviderBR(item.mediaType, item.id)
                providerCache[item.id] = provider
                if (sectionSubtitle.tag == item.id) show(provider)
            }
        }
    }

    private fun mediaRows(): List<HorizontalScrollView> =
        (0 until contentContainer.childCount).mapNotNull { contentContainer.getChildAt(it) as? HorizontalScrollView }

    private fun mediaCards(): List<View> = mediaRows().flatMap { scroll ->
        val row = scroll.getChildAt(0) as ViewGroup
        (0 until row.childCount).map { row.getChildAt(it) }
    }

    private val rowPages = mutableMapOf<String, Int>()

    /** "Mais títulos" de uma fileira. A página só avança se a busca trouxer resultado. */
    private fun loadMore(tab: String, tv: Boolean) {
        if (isLoadingMedia) return
        isLoadingMedia = true
        val trending = tab == "trending"
        val items = if (trending) trendingItems else discoverItems
        val key = "${tab}_$tv"
        var page = rowPages[key] ?: if (trending) trendingPage else discoverPage
        lifecycleScope.launch {
            try {
                page++
                val got = if (trending) TmdbClient.fetchTrending(page, tv) else TmdbClient.fetchDiscover(page, tv)
                if (got.isEmpty()) {
                    showToast("Não foi possível carregar mais títulos")
                    return@launch
                }
                rowPages[key] = page
                val ids = items.map { it.id }.toSet()
                val added = got.filter { it.id !in ids }
                if (added.isEmpty()) {
                    showToast("Nenhum título novo. Tente novamente.")
                    return@launch
                }
                items.addAll(added)
                if (activeTab == tab) {
                    renderMediaList(items, true, tab, items.indexOf(added.first()))
                }
            } finally {
                isLoadingMedia = false
            }
        }
    }

    private fun showMediaActionDialog(item: MediaItem) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val inWatchLater = activeTab == "watch_later"
        val typeLabel = if (item.stremioType == "series") "Série" else "Filme"
        val provider = item.provider.ifBlank { providerCache[item.id].orEmpty() }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#F20C2B32"))
            }
        }
        panel.addView(TextView(this).apply {
            text = item.title
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        panel.addView(TextView(this).apply {
            text = listOf("$typeLabel • ${item.genre} • ★ ${item.rating}", provider)
                .filter { it.isNotBlank() }.joinToString("  •  ")
            setTextColor(Color.parseColor("#9CC8CD"))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(12))
        })

        val options = mutableListOf<Pair<String, () -> Unit>>(
            "Assistir trailer" to { openTrailerForItem(item) },
            (if (item.stremioType == "series") "Assistir série" else "Assistir filme") to { openInNuvio(item) }
        )
        if (inWatchLater) {
            options.add("Marcar como assistido" to { markAsWatched(item) })
        } else {
            options.add("Assistir depois" to { saveForLater(item, provider) })
        }

        val rows = options.map { (label, action) ->
            TextView(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(Color.WHITE)
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(dp(300), dp(48)).apply { topMargin = dp(8) }
                background = makeListItemBg(focused = false)
                setOnFocusChangeListener { v, hasFocus -> v.background = makeListItemBg(hasFocus) }
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
                panel.addView(this)
            }
        }
        linkVertically(rows)

        dialog.setContentView(panel)
        dialog.window?.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        rows.first().post { rows.first().requestFocus() }
    }

    private fun makeListItemBg(focused: Boolean): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(Color.parseColor(if (focused) "#CC2563EB" else "#22FFFFFF"))
        if (focused) setStroke(dp(1), Color.WHITE)
    }

    /** Navegação D-pad explícita: o foco nunca sai da lista. */
    private fun linkVertically(rows: List<View>) {
        rows.forEachIndexed { i, row ->
            row.nextFocusUpId = rows[(i - 1).coerceAtLeast(0)].id
            row.nextFocusDownId = rows[(i + 1).coerceAtMost(rows.lastIndex)].id
            row.nextFocusLeftId = row.id
            row.nextFocusRightId = row.id
        }
    }

    private fun saveForLater(item: MediaItem, provider: String) {
        if (watchLaterStore.contains(item.id)) {
            showToast("Já está em Assistir Depois")
            return
        }
        watchLaterStore.add(item, providerOverride = provider)
        showToast("Salvo em Assistir Depois")
        // Atualiza o ícone de salvo mantendo o foco no mesmo cartaz.
        val items = if (activeTab == "trending") trendingItems else discoverItems
        val index = items.indexOfFirst { it.id == item.id }
        renderMediaList(items, items.isNotEmpty(), activeTab, index.takeIf { it >= 0 })
    }

    private fun markAsWatched(item: MediaItem) {
        val index = watchLaterStore.getAll().indexOfFirst { it.id == item.id }
        watchLaterStore.remove(item.id)
        showToast("Marcado como assistido")
        showWatchLaterTab()
        val count = watchLaterStore.getAll().size
        if (count == 0) {
            btnWatchLater.requestFocus()
        } else {
            val next = index.coerceIn(0, count - 1)
            contentContainer.post { mediaCards().getOrNull(next)?.requestFocus() }
        }
    }

    private val useStremio get() = prefs.getBoolean("use_stremio", false)
    private val useSmartTube get() = prefs.getBoolean("use_smarttube", false)

    /** Painel no estilo da launcher, ancorado abaixo do botão informado (ou centralizado). */
    private fun showPanel(
        title: String,
        options: List<String>,
        anchor: View? = utilityViews["config"],
        widthDp: Int = 250,
        initialFocusIndex: Int = 0,
        dismissOnPick: Boolean = true,
        onPick: (Int) -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F507202A"))
                setStroke(dp(1), Color.parseColor("#22FFFFFF"))
            }
        }
        panel.addView(TextView(this).apply {
            text = title.uppercase(Locale("pt", "BR"))
            setTextColor(Color.parseColor("#88A8B2"))
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), 0, dp(12), dp(8))
        })
        val rows = options.mapIndexed { index, label ->
            TextView(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(38)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dp(3)
                }
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                background = makeListItemBg(focused = false)
                setOnFocusChangeListener { v, hasFocus -> v.background = makeListItemBg(hasFocus) }
                setOnClickListener {
                    if (dismissOnPick) dialog.dismiss()
                    onPick(index)
                }
                panel.addView(this)
            }
        }
        if (rows.isNotEmpty()) linkVertically(rows)
        dialog.setContentView(ScrollView(this).apply { addView(panel) })
        val panelW = dp(widthDp)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (anchor != null && anchor.isAttachedToWindow) {
                val anchorPos = IntArray(2).also { anchor.getLocationInWindow(it) }
                val screenW = resources.displayMetrics.widthPixels
                val desiredX = (anchorPos[0] + anchor.width / 2 - panelW / 2)
                    .coerceIn(dp(12), (screenW - panelW - dp(12)).coerceAtLeast(dp(12)))
                val desiredY = anchorPos[1] + anchor.height + dp(6)
                setGravity(Gravity.TOP or Gravity.START)
                attributes = attributes.apply {
                    x = desiredX
                    y = desiredY
                }
            } else {
                setGravity(Gravity.CENTER)
            }
            setDimAmount(0.35f)
        }
        dialog.show()
        dialog.window?.setLayout(panelW, ViewGroup.LayoutParams.WRAP_CONTENT)
        rows.getOrNull(initialFocusIndex.coerceIn(0, (rows.lastIndex).coerceAtLeast(0)))?.let { target ->
            target.post { target.requestFocus() }
        }
    }

    private fun showToolsMenu() {
        val options = listOf("Apps recentes", "Encerrar apps e limpar", "Wi-Fi", "Entradas HDMI", "Reprodutores", "Configurações da TV")
        showPanel("Ajustes", options) { which ->
            when (which) {
                0 -> toggleRecentsMode()
                1 -> { closeAllBackgroundApps(); clearAppCache() }
                2 -> startActivitySafe(Intent(Settings.ACTION_WIFI_SETTINGS))
                3 -> toggleHdmiBar()
                4 -> showPlayerSettings()
                else -> startActivitySafe(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    private fun showPlayerSettings() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F507202A"))
                setStroke(dp(1), Color.parseColor("#22FFFFFF"))
            }
        }
        panel.addView(TextView(this).apply {
            text = "REPRODUTORES (OK ALTERNA)"
            setTextColor(Color.parseColor("#88A8B2"))
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), 0, dp(12), dp(8))
        })
        fun labelFor(index: Int) = if (index == 0) {
            "Filmes e séries: " + if (useStremio) "Stremio" else "Nuvio"
        } else {
            "Trailers e lives: " + if (useSmartTube) "SmartTube" else "TizenTube"
        }
        val rows = (0..2).map { index ->
            TextView(this).apply {
                id = View.generateViewId()
                text = if (index == 2) "Lista IPTV" else labelFor(index)
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(38)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dp(3)
                }
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                background = makeListItemBg(focused = false)
                setOnFocusChangeListener { v, hasFocus -> v.background = makeListItemBg(hasFocus) }
                setOnClickListener {
                    if (index == 2) {
                        dialog.dismiss()
                        Iptv.showSettings(this@MainActivity, footballMatches.flatMap { it.channels }) { if (activeTab == "football") renderFootballGrid() }
                        return@setOnClickListener
                    }
                    if (index == 0) prefs.edit().putBoolean("use_stremio", !useStremio).apply()
                    else prefs.edit().putBoolean("use_smarttube", !useSmartTube).apply()
                    text = labelFor(index)
                }
                panel.addView(this)
            }
        }
        linkVertically(rows)
        dialog.setContentView(ScrollView(this).apply { addView(panel) })
        val panelW = dp(260)
        val anchor = utilityViews["config"]
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (anchor != null && anchor.isAttachedToWindow) {
                val anchorPos = IntArray(2).also { anchor.getLocationInWindow(it) }
                val screenW = resources.displayMetrics.widthPixels
                val desiredX = (anchorPos[0] + anchor.width / 2 - panelW / 2)
                    .coerceIn(dp(12), (screenW - panelW - dp(12)).coerceAtLeast(dp(12)))
                val desiredY = anchorPos[1] + anchor.height + dp(6)
                setGravity(Gravity.TOP or Gravity.START)
                attributes = attributes.apply {
                    x = desiredX
                    y = desiredY
                }
            } else {
                setGravity(Gravity.CENTER)
            }
            setDimAmount(0.35f)
        }
        dialog.show()
        dialog.window?.setLayout(panelW, ViewGroup.LayoutParams.WRAP_CONTENT)
        rows.first().post { rows.first().requestFocus() }
    }

    private fun openInNuvio(item: MediaItem) {
        lifecycleScope.launch {
            val imdbId = item.imdbId.takeIf { TmdbClient.isValidImdbId(it) }
                ?: imdbCache[item.id]
                ?: TmdbClient.fetchImdbId(item.mediaType, item.id).also { fetched ->
                    if (fetched.isNotBlank()) imdbCache[item.id] = fetched
                }
            if (imdbId.isNotBlank()) watchLaterStore.updateImdbId(item.id, imdbId)
            val player = if (useStremio) "Stremio" else "Nuvio"
            val result = if (useStremio) {
                ExternalApps.openStremio(this@MainActivity, item.stremioType, imdbId)
            } else {
                ExternalApps.openNuvio(this@MainActivity, item.stremioType, imdbId)
            }
            when (result) {
                ExternalApps.Result.OPENED -> Unit
                ExternalApps.Result.APP_ONLY -> showToast("Procure “${item.title}” no $player")
                ExternalApps.Result.FAILED -> showToast("$player não encontrado nesta TV")
            }
        }
    }

    private fun openTrailerForItem(item: MediaItem) {
        lifecycleScope.launch {
            try {
                val ytKey = TmdbClient.fetchTrailerYouTubeKey(item.mediaType, item.id).first
                if (ytKey == null) {
                    showToast("Trailer não encontrado para este título")
                    return@launch
                }
                saveTrailerReturn(item)
                val url = "https://www.youtube.com/watch?v=$ytKey"
                when (ExternalApps.openVideo(this@MainActivity, url, useSmartTube)) {
                    ExternalApps.Result.OPENED -> Unit
                    ExternalApps.Result.APP_ONLY -> showToast("App escolhido não abriu; usando o padrão")
                    ExternalApps.Result.FAILED -> showToast("Não foi possível abrir o trailer")
                }
            } catch (_: Exception) {
                showToast("Não foi possível buscar o trailer")
            }
        }
    }

    private fun addInfoCard(text: String) {
        contentContainer.addView(TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#CBDCE0"))
            textSize = 14f
            setPadding(dp(16), dp(14), dp(16), dp(14))
        })
    }

    // ------------------------------------------------------------------
    // FAIXA INFERIOR: APLICATIVOS, ORGANIZAR E MULTITAREFAS (SEM BLUR)
    // ------------------------------------------------------------------

    private fun loadRecentPackages() {
        val saved = prefs.getString("recent_apps", null).orEmpty()
        recentPackages.clear()
        if (saved.isNotBlank()) {
            recentPackages.addAll(saved.split(",").map { it.trim() }.filter { it.isNotEmpty() })
        }
    }

    private fun saveRecentPackages() {
        prefs.edit().putString("recent_apps", recentPackages.distinct().take(16).joinToString(",")).apply()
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
        val matched = defaultPinnedPackages.filter { it in installed }.toMutableList()
        if (matched.isEmpty()) {
            getLaunchableApps()
                .map { it.activityInfo.packageName }
                .filterNot { it.contains("sony", true) || it.contains("settings", true) }
                .take(5)
                .forEach { matched.add(it) }
        }
        return matched.distinct()
    }

    private fun savePinnedPackages(packages: List<String>) {
        prefs.edit().putString("pinned_apps", packages.distinct().joinToString(",")).apply()
    }

    private fun rebuildDock(focusPackage: String? = null) {
        if (isRecentsMode) {
            renderRecentsCarousel(focusFirst = false)
            return
        }
        dockLabel.text = "APLICATIVOS"
        if (isReorderMode) {
            dockHint.visibility = View.VISIBLE
            dockHint.text = "MODO ORGANIZAR • Use ◀ ▶ para mover • OK ou VOLTAR para salvar"
        } else {
            dockHint.visibility = View.GONE
        }

        dockContainer.removeAllViews()
        val pm = packageManager
        val pinned = getPinnedPackages()
        val launchableMap = getLaunchableApps().associateBy { it.activityInfo.packageName }
        var viewToFocus: View? = null

        pinned.forEachIndexed { idx, pkg ->
            val info = launchableMap[pkg] ?: return@forEachIndexed
            val label = info.loadLabel(pm).toString()
            val bannerOrIcon: Drawable? = try {
                info.activityInfo.loadBanner(pm)
                    ?: info.activityInfo.applicationInfo.loadBanner(pm)
                    ?: info.loadIcon(pm)
            } catch (_: Exception) {
                info.loadIcon(pm)
            }
            val isBeingMoved = isReorderMode && reorderingPackage == pkg

            val tile = createAppTile(
                label = label,
                drawable = bannerOrIcon,
                glyph = null,
                widthDp = 116,
                heightDp = 66,
                highlightReorder = isBeingMoved,
                onClick = {
                    if (isReorderMode) {
                        exitReorderMode()
                    } else {
                        launchPackage(pkg)
                    }
                },
                onLongClick = {
                    showPinnedAppOptions(pkg, label, idx, pinned.lastIndex)
                    true
                }
            )
            tile.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when {
                    isReorderMode && reorderingPackage == pkg && keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                        movePinnedApp(pkg, -1)
                        true
                    }
                    isReorderMode && reorderingPackage == pkg && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        movePinnedApp(pkg, +1)
                        true
                    }
                    keyCode == KeyEvent.KEYCODE_MENU -> {
                        showPinnedAppOptions(pkg, label, idx, pinned.lastIndex)
                        true
                    }
                    else -> false
                }
            }
            if (pkg == focusPackage) viewToFocus = tile
            dockContainer.addView(tile)
        }

        if (!isReorderMode) {
            dockContainer.addView(
                createAppTile(
                    label = "Adicionar",
                    drawable = null,
                    glyph = "+",
                    widthDp = 82,
                    heightDp = 66,
                    highlightReorder = false,
                    onClick = { openAllAppsDrawer() },
                    onLongClick = null
                )
            )
            dockContainer.addView(
                createAppTile(
                    label = "Todos os apps",
                    drawable = null,
                    glyph = "≡",
                    widthDp = 104,
                    heightDp = 66,
                    highlightReorder = false,
                    onClick = { openAllAppsDrawer() },
                    onLongClick = {
                        toggleRecentsMode()
                        true
                    }
                )
            )
        }

        viewToFocus?.let { target -> dockContainer.post { target.requestFocus() } }
    }

    private fun showPinnedAppOptions(pkg: String, label: String, index: Int, lastIndex: Int) {
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options.add("Abrir $label" to { launchPackage(pkg) })
        if (index > 0) options.add("← Mover para a esquerda" to { movePinnedApp(pkg, -1) })
        if (index < lastIndex) options.add("→ Mover para a direita" to { movePinnedApp(pkg, +1) })
        options.add("⇄ Modo organizar (usar ◀ ▶)" to {
            isReorderMode = true
            reorderingPackage = pkg
            rebuildDock(focusPackage = pkg)
        })
        options.add("Remover da tela inicial" to {
            val updated = getPinnedPackages().apply { remove(pkg) }
            savePinnedPackages(updated)
            rebuildDock()
        })

        showPanel(label, options.map { it.first }, anchor = null, widthDp = 300) { which ->
            options[which].second()
        }
    }

    private fun movePinnedApp(pkg: String, delta: Int) {
        val list = getPinnedPackages()
        val idx = list.indexOf(pkg)
        if (idx == -1) return
        val newIdx = (idx + delta).coerceIn(0, list.lastIndex)
        if (newIdx == idx) return
        list.removeAt(idx)
        list.add(newIdx, pkg)
        savePinnedPackages(list)
        rebuildDock(focusPackage = pkg)
    }

    private fun exitReorderMode() {
        isReorderMode = false
        reorderingPackage = null
        showToast("Ordem dos aplicativos salva")
        rebuildDock()
    }

    // --- Multitarefas / Apps Recentes estilo Google TV (SEM blur de tela inteira!) ---

    private fun toggleRecentsMode() {
        closeOverlays()
        if (activeTab == "football") showContentTab(previousContentTab)
        if (isRecentsMode) {
            exitRecentsMode()
        } else {
            isReorderMode = false
            reorderingPackage = null
            isRecentsMode = true
            refreshUtilityStyles()
            renderRecentsCarousel(focusFirst = true)
        }
    }

    private fun exitRecentsMode() {
        isRecentsMode = false
        refreshUtilityStyles()
        rebuildDock()
    }

    private fun renderRecentsCarousel(focusFirst: Boolean) {
        loadRecentPackages()
        dockLabel.text = "APPS RECENTES"
        dockHint.visibility = View.GONE
        dockHint.text = "Voltar para fechar • Indicações permanecem ativas"
        dockContainer.removeAllViews()

        // Botão "Encerrar todos" no início da fila (extrema esquerda)
        val closeAllTile = createAppTile(
            label = "Encerrar todos",
            drawable = null,
            glyph = "✕",
            widthDp = 112,
            heightDp = 66,
            highlightReorder = false,
            accentHex = "#3B82F6",
            onClick = { closeAllBackgroundApps() },
            onLongClick = null
        )
        closeAllTile.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                dockContainer.post { exitRecentsMode() }
                false
            } else {
                false
            }
        }
        dockContainer.addView(closeAllTile)

        val pm = packageManager
        val launchableMap = getLaunchableApps().associateBy { it.activityInfo.packageName }
        val validRecents = recentPackages.filter { it in launchableMap && it != packageName }

        if (validRecents.isEmpty()) {
            dockContainer.addView(TextView(this).apply {
                text = "Nenhum aplicativo aberto recentemente pelo launcher."
                setTextColor(Color.parseColor("#B4CCD0"))
                textSize = 12f
                setPadding(dp(14), dp(12), dp(14), dp(12))
            })
        } else {
            validRecents.forEach { pkg ->
                val info = launchableMap[pkg] ?: return@forEach
                val label = info.loadLabel(pm).toString()
                val drawable: Drawable? = try {
                    info.activityInfo.loadBanner(pm)
                        ?: info.activityInfo.applicationInfo.loadBanner(pm)
                        ?: info.loadIcon(pm)
                } catch (_: Exception) {
                    info.loadIcon(pm)
                }
                val tile = createAppTile(
                    label = label,
                    drawable = drawable,
                    glyph = null,
                    widthDp = 118,
                    heightDp = 66,
                    highlightReorder = false,
                    onClick = { launchPackage(pkg) },
                    onLongClick = {
                        killSingleBackgroundApp(pkg, label)
                        true
                    }
                )
                dockContainer.addView(tile)
            }
        }

        if (focusFirst) {
            dockContainer.post { closeAllTile.requestFocus() }
        }
    }

    private fun killSingleBackgroundApp(pkg: String, label: String) {
        forceStop(listOf(pkg), "$label encerrado") {
            recentPackages.remove(pkg)
            saveRecentPackages()
            renderRecentsCarousel(focusFirst = true)
        }
    }

    private fun closeAllBackgroundApps() {
        val apps = getLaunchableApps().map { it.activityInfo.packageName } + recentPackages
        forceStop(apps, "Apps encerrados") {
            recentPackages.clear()
            saveRecentPackages()
            if (isRecentsMode) exitRecentsMode()
        }
    }

    private fun forceStop(packages: List<String>, done: String, onSuccess: () -> Unit) {
        showToast("Encerrando… se a TV pedir, marque \"Sempre permitir\"")
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = AdbCleaner.forceStop(applicationContext, packages)
            withContext(Dispatchers.Main) {
                if (ok) {
                    onSuccess()
                    showToast(done)
                } else {
                    showToast("Não foi possível usar o ADB. Verifique a depuração de rede da TV.")
                }
            }
        }
    }

    private fun createAppTile(
        label: String,
        drawable: Drawable?,
        glyph: String?,
        widthDp: Int,
        heightDp: Int,
        highlightReorder: Boolean,
        accentHex: String = "#60A5FA",
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)?
    ): FrameLayout {
        val radiusPx = dp(13).toFloat()
        val tile = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp)).apply {
                rightMargin = dp(9)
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
                setColor(Color.parseColor(if (accentHex == "#3B82F6") "#44361318" else "#CC0D2329"))
            }
            foreground = makeCardBorder(focused = highlightReorder, radiusPx = radiusPx, accentHex = accentHex)
        }

        if (drawable != null) {
            val w = drawable.intrinsicWidth
            val h = drawable.intrinsicHeight
            val isWideBanner = w > 0 && h > 0 && w > h
            tile.addView(ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    if (!isWideBanner) setMargins(dp(8), dp(6), dp(8), dp(18))
                }
                scaleType = if (isWideBanner) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                setImageDrawable(drawable)
            })
            tile.addView(TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 9.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(2), dp(6), dp(2))
                setBackgroundColor(Color.parseColor("#B8051318"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            })
        } else {
            tile.addView(TextView(this).apply {
                text = glyph.orEmpty()
                setTextColor(Color.parseColor(if (accentHex == "#3B82F6") "#FCA5A5" else "#E2F1F3"))
                textSize = 20f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    bottomMargin = dp(12)
                }
            })
            tile.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#DCEEEF"))
                textSize = 9.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(1), dp(4), dp(4))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            })
        }

        tile.setOnFocusChangeListener { v, hasFocus ->
            (v as FrameLayout).foreground = makeCardBorder(
                focused = hasFocus || highlightReorder,
                radiusPx = radiusPx,
                accentHex = accentHex
            )
            val s = if (hasFocus) 1.055f else 1.0f
            v.animate().scaleX(s).scaleY(s).setDuration(110).start()
        }
        tile.setOnClickListener { onClick() }
        if (onLongClick != null) tile.setOnLongClickListener { onLongClick() }
        return tile
    }

    private fun makeCardBorder(
        focused: Boolean,
        radiusPx: Float,
        accentHex: String = "#60A5FA"
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(Color.parseColor(if (focused) "#2E60A5FA" else "#00000000"))
        if (focused) setStroke((1.5f * resources.displayMetrics.density).toInt(), Color.parseColor(accentHex))
    }

    // Enquanto um overlay está aberto, o D-pad não alcança a tela de trás.
    private fun lockBackgroundFocus() {
        val root = findViewById<ViewGroup>(R.id.rootContainer)
        if (root.descendantFocusability != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            focusBeforeOverlay = currentFocus
            root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }

    private fun unlockBackgroundFocus() {
        val root = findViewById<ViewGroup>(R.id.rootContainer)
        root.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        val target = focusBeforeOverlay?.takeIf { it.isAttachedToWindow && it.isShown } ?: btnDiscover
        focusBeforeOverlay = null
        target.requestFocus()
    }

    // ------------------------------------------------------------------
    // GAVETA / GRADE LATERAL DIREITA "TODOS OS APPS"
    // ------------------------------------------------------------------

    private fun openAllAppsDrawer(animate: Boolean = true, focusPackage: String? = null) {
        closeHdmiBar()
        lockBackgroundFocus()
        appsDrawerOverlay.removeAllViews()

        val dim = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#88040F14"))
            setOnClickListener { closeAppsDrawer() }
        }
        appsDrawerOverlay.addView(dim)

        val dm = resources.displayMetrics
        val drawerW = (dm.widthPixels * 0.46f).toInt().coerceIn(dp(360), dp(540))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            layoutParams = FrameLayout.LayoutParams(drawerW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#F50A2830"), Color.parseColor("#F505161D"))
            ).apply {
            }
            translationX = if (animate) drawerW.toFloat() else 0f
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = "TODOS OS APPS"
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    letterSpacing = 0.06f
                })
                addView(TextView(this@MainActivity).apply {
                    text = "OK: abrir  •  Segurar OK / MENU: fixar ou remover"
                    setTextColor(Color.parseColor("#9CC2C7"))
                    textSize = 10f
                })
            })
        }
        panel.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }
        val grid = GridLayout(this).apply {
            columnCount = 3
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(2), dp(4), dp(2), dp(12))
        }

        val pm = packageManager
        val pinned = getPinnedPackages().toSet()
        val apps = getLaunchableApps()
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase(Locale("pt", "BR")) }

        val gap = dp(10)
        val tileW = ((drawerW - dp(44) - gap * 3) / 3).coerceAtLeast(dp(92))

        var focusView: View? = null
        apps.forEach { info ->
            val pkg = info.activityInfo.packageName
            val label = info.loadLabel(pm).toString()
            val isPinned = pkg in pinned
            val drawable: Drawable? = try {
                info.activityInfo.loadBanner(pm)
                    ?: info.activityInfo.applicationInfo.loadBanner(pm)
                    ?: info.loadIcon(pm)
            } catch (_: Exception) {
                info.loadIcon(pm)
            }

            val itemCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(dp(4), dp(4), dp(4), dp(6))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = tileW
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
                }
            }

            val radiusPx = dp(11).toFloat()
            val iconBox = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56))
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                    }
                }
                background = GradientDrawable().apply {
                    cornerRadius = radiusPx
                    setColor(Color.parseColor("#CC0D2329"))
                }
                foreground = makeCardBorder(focused = false, radiusPx = radiusPx)
            }
            if (drawable != null) {
                val wide = drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0 &&
                    drawable.intrinsicWidth > drawable.intrinsicHeight
                iconBox.addView(ImageView(this).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ).apply {
                        if (!wide) setMargins(dp(8), dp(6), dp(8), dp(6))
                    }
                    scaleType = if (wide) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(drawable)
                })
            }
            if (isPinned) {
                iconBox.addView(ImageView(this).apply {
                    setImageDrawable(BrandLogos.makeIcon(this@MainActivity, "check_circle", 12, "#60A5FA"))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#C806181C"))
                    }
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                    layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP or Gravity.END).apply {
                        topMargin = dp(4)
                        rightMargin = dp(4)
                    }
                })
            }

            // Nome do app logo abaixo do ícone
            val nameTv = TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#DCEEEF"))
                textSize = 10f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(5), dp(2), 0)
            }

            itemCol.addView(iconBox)
            itemCol.addView(nameTv)

            itemCol.setOnFocusChangeListener { v, hasFocus ->
                iconBox.foreground = makeCardBorder(focused = hasFocus, radiusPx = radiusPx)
                nameTv.setTextColor(Color.parseColor(if (hasFocus) "#FFFFFF" else "#DCEEEF"))
                val s = if (hasFocus) 1.055f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(100).start()
            }
            itemCol.setOnClickListener {
                closeAppsDrawer()
                launchPackage(pkg)
            }
            val togglePinAction = {
                val updated = getPinnedPackages()
                if (pkg in updated) {
                    updated.remove(pkg)
                    showToast("$label removido da tela inicial")
                } else {
                    updated.add(pkg)
                    showToast("$label fixado na tela inicial")
                }
                savePinnedPackages(updated)
                rebuildDock()
                openAllAppsDrawer(animate = false, focusPackage = pkg)
            }
            itemCol.setOnLongClickListener {
                togglePinAction()
                true
            }
            itemCol.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_MENU) {
                    togglePinAction()
                    true
                } else {
                    false
                }
            }
            if (pkg == focusPackage) focusView = itemCol
            grid.addView(itemCol)
        }

        val cells = (0 until grid.childCount).map { grid.getChildAt(it) }
        cells.forEach { it.id = View.generateViewId() }
        cells.forEachIndexed { i, cell ->
            val col = i % 3
            cell.nextFocusLeftId = cells[(i - 1).coerceAtLeast(0)].id
            cell.nextFocusRightId = cells[(i + 1).coerceAtMost(cells.lastIndex)].id
            cell.nextFocusUpId = if (i >= 3) cells[i - 3].id else cell.id
            // Última linha incompleta: desce para o último item.
            cell.nextFocusDownId = when {
                i + 3 <= cells.lastIndex -> cells[i + 3].id
                i / 3 < cells.lastIndex / 3 -> cells.last().id
                else -> cell.id
            }
        }

        scroll.addView(grid)
        panel.addView(scroll)
        appsDrawerOverlay.addView(panel)
        appsDrawerOverlay.visibility = View.VISIBLE

        if (animate) {
            panel.animate()
                .translationX(0f)
                .setDuration(220)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        grid.post { (focusView ?: grid.getChildAt(0))?.requestFocus() }
    }

    private fun closeAppsDrawer() {
        if (appsDrawerOverlay.visibility != View.VISIBLE) return
        appsDrawerOverlay.visibility = View.GONE
        appsDrawerOverlay.removeAllViews()
        unlockBackgroundFocus()
    }

    // ------------------------------------------------------------------
    // LISTA SUSPENSA DE ENTRADAS HDMI
    // ------------------------------------------------------------------

    private fun toggleHdmiBar() {
        if (hdmiBarOverlay.visibility == View.VISIBLE) {
            closeHdmiBar()
        } else {
            openHdmiBar()
        }
    }

    private data class HdmiInput(val name: String, val inputId: String?, val port: Int)

    /** Entradas informadas pela TV; se não houver, HDMI 1 a 4. */
    private fun getHdmiInputs(): List<HdmiInput> {
        val found = try {
            (getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager)?.tvInputList.orEmpty()
                .filter { it.type == TvInputInfo.TYPE_HDMI && it.isPassthroughInput && it.parentId == null }
                .sortedBy { it.id }
                .mapIndexed { i, info ->
                    val name = info.loadLabel(this)?.toString().orEmpty().ifBlank { "HDMI ${i + 1}" }
                    HdmiInput(name, info.id, i + 1)
                }
        } catch (_: Exception) {
            emptyList()
        }
        return found.ifEmpty { (1..4).map { HdmiInput("HDMI $it", null, it) } }
    }

    private fun openHdmiBar() {
        closeAppsDrawer()
        val anchor = utilityViews["config"] ?: return
        lockBackgroundFocus()
        focusBeforeOverlay = anchor
        hdmiBarOverlay.removeAllViews()

        hdmiBarOverlay.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { closeHdmiBar() }
        })

        val menuW = dp(190)
        val anchorPos = IntArray(2).also { anchor.getLocationInWindow(it) }
        val rootPos = IntArray(2).also { findViewById<View>(R.id.screenRoot).getLocationInWindow(it) }
        val screenW = resources.displayMetrics.widthPixels
        val left = (anchorPos[0] - rootPos[0] + anchor.width / 2 - menuW / 2)
            .coerceIn(dp(8), (screenW - menuW - dp(8)).coerceAtLeast(dp(8)))
        val top = anchorPos[1] - rootPos[1] + anchor.height + dp(6)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#FA07202A"))
            }
        }

        val rows = getHdmiInputs().map { input ->
            LinearLayout(this).apply {
                id = View.generateViewId()
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                background = makeListItemBg(focused = false)
                setOnFocusChangeListener { v, hasFocus -> v.background = makeListItemBg(hasFocus) }
                setOnClickListener {
                    closeHdmiBar()
                    openHdmi(input)
                }
                addView(ImageView(this@MainActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
                    setImageDrawable(BrandLogos.makeIcon(this@MainActivity, "hdmi", 18, "#FFFFFF"))
                })
                addView(TextView(this@MainActivity).apply {
                    text = input.name
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                list.addView(this)
            }
        }
        linkVertically(rows)

        // ScrollView para TVs com muitas entradas.
        hdmiBarOverlay.addView(ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(menuW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = left
                topMargin = top
                gravity = Gravity.TOP or Gravity.LEFT
            }
            addView(list)
        })
        hdmiBarOverlay.visibility = View.VISIBLE
        refreshUtilityStyles()
        rows.first().post { rows.first().requestFocus() }
    }

    private fun closeHdmiBar() {
        if (hdmiBarOverlay.visibility != View.VISIBLE) return
        hdmiBarOverlay.visibility = View.GONE
        hdmiBarOverlay.removeAllViews()
        unlockBackgroundFocus()
        refreshUtilityStyles()
    }

    private fun closeOverlays() {
        closeAppsDrawer()
        closeHdmiBar()
    }

    private fun openHdmiInput(port: Int) {
        openHdmi(getHdmiInputs().firstOrNull { it.port == port } ?: HdmiInput("HDMI $port", null, port))
    }

    private fun openHdmi(input: HdmiInput) {
        val ids = input.inputId?.let { listOf(it) }
            ?: listOf("com.sony.dtv.sc.inputservice/.TvInputService/HW${input.port}")
        val candidates = ids.map { Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(it)) } +
            Intent("com.sony.dtv.intent.action.HDMI_${input.port}")
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
                // tenta próxima opção
            }
        }
        showToast("Use o botão Input da TV para abrir ${input.name}")
    }

    // ------------------------------------------------------------------
    // COMANDOS DE VOZ PERSONALIZADOS (SpeechRecognizer NATIVO)
    // ------------------------------------------------------------------

    private fun setupVoiceBanner() {
        voiceBanner.background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(Color.parseColor("#E6061C22"))
        }
        voiceDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EF4444"))
        }
    }

    private fun triggerVoiceCommand() {
        if (isListeningVoice) {
            stopVoiceListening(hideBanner = true)
            return
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        beginSpeechRecognition()
    }

    private fun beginSpeechRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showToast("Serviço de reconhecimento de voz indisponível nesta TV")
            return
        }
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
            // ignora
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                showVoiceFeedback("Ouvindo...")
            }

            override fun onBeginningOfSpeech() {
                showVoiceFeedback("Ouvindo sua voz...")
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                showVoiceFeedback("Processando comando...")
            }

            override fun onError(error: Int) {
                if (speechRecognizer !== recognizer || !isListeningVoice) return
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Não entendi o comando"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nenhum som detectado"
                    SpeechRecognizer.ERROR_AUDIO -> "Erro ao capturar áudio"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Sem rede para reconhecer voz"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Sem permissão de microfone"
                    else -> "Não foi possível ouvir agora"
                }
                stopVoiceListening(hideBanner = true)
                showToast(msg)
            }

            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                stopVoiceListening(hideBanner = true)
                handleSpokenCommand(spoken)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) showVoiceFeedback("“$partial”")
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        isListeningVoice = true
        refreshUtilityStyles()
        showVoiceFeedback("Ouvindo...")
        startMicPulse()

        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            stopVoiceListening(hideBanner = true)
            showToast("Não foi possível iniciar o microfone")
        }
    }

    private fun handleSpokenCommand(spoken: String) {
        when (val res = VoiceCommandRouter.route(this, spoken, smartTube = useSmartTube)) {
            is VoiceRouteResult.Opened -> showToast("Abrindo ${res.appName}")
            is VoiceRouteResult.NotInstalled -> showToast("${res.appName} não encontrado (${res.packageName})")
            VoiceRouteResult.EmptyQuery -> showToast("Nenhuma fala reconhecida")
        }
    }

    private fun showVoiceFeedback(text: String) {
        voiceStatusText.text = text
        voiceBanner.visibility = View.VISIBLE
    }

    private fun startMicPulse() {
        micPulseJob?.cancel()
        micPulseJob = lifecycleScope.launch {
            var dim = false
            while (isActive && isListeningVoice) {
                voiceDot.animate().alpha(if (dim) 0.25f else 1.0f).setDuration(420).start()
                dim = !dim
                delay(450L)
            }
            voiceDot.alpha = 1.0f
        }
    }

    private fun stopVoiceListening(hideBanner: Boolean) {
        isListeningVoice = false
        micPulseJob?.cancel()
        val old = speechRecognizer
        speechRecognizer = null
        try {
            old?.setRecognitionListener(null)
            old?.destroy()
        } catch (_: Exception) {
            // ignora
        }
        if (hideBanner) voiceBanner.visibility = View.GONE
        refreshUtilityStyles()
    }

    // ------------------------------------------------------------------
    // MAPEAMENTO DE TECLAS DO CONTROLE REMOTO
    // ------------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (keepsRow(event)) return true
        val code = event.keyCode

        // Botão Apps: clique curto -> gaveta Todos os Apps; long press -> Apps Recentes (com fallback por tempo!)
        if (code == KeyEvent.KEYCODE_ALL_APPS || code == KeyEvent.KEYCODE_APP_SWITCH) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) {
                    appsKeyDownTime = event.downTime
                    appsKeyLongTriggered = false
                } else if (!appsKeyLongTriggered && (event.eventTime - appsKeyDownTime) >= longPressThresholdMs) {
                    appsKeyLongTriggered = true
                    toggleRecentsMode()
                }
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                // Soltura sem o "pressionar" correspondente (ex.: tecla iniciada em outro app).
                // Algumas TVs entregam só a soltura: trata como toque curto.
                if (appsKeyDownTime == 0L || event.downTime != appsKeyDownTime) {
                    if (appsDrawerOverlay.visibility == View.VISIBLE) closeAppsDrawer() else openAllAppsDrawer()
                    return true
                }
                val heldMs = event.eventTime - appsKeyDownTime
                if (!appsKeyLongTriggered) {
                    if (heldMs >= longPressThresholdMs) {
                        toggleRecentsMode()
                    } else {
                        if (appsDrawerOverlay.visibility == View.VISIBLE) closeAppsDrawer() else openAllAppsDrawer()
                    }
                }
                appsKeyLongTriggered = false
                return true
            }
        }

        if (code == KeyEvent.KEYCODE_SEARCH) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) triggerVoiceCommand()
            return true
        }

        // Botão HDMI / Input do controle
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (code) {
                KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_AVR_INPUT -> {
                    toggleHdmiBar()
                    return true
                }
                KeyEvent.KEYCODE_TV_INPUT_HDMI_1 -> { openHdmiInput(1); return true }
                KeyEvent.KEYCODE_TV_INPUT_HDMI_2 -> { openHdmiInput(2); return true }
                KeyEvent.KEYCODE_TV_INPUT_HDMI_3 -> { openHdmiInput(3); return true }
                KeyEvent.KEYCODE_TV_INPUT_HDMI_4 -> { openHdmiInput(4); return true }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun handleBackNavigation() {
        when {
            isListeningVoice -> stopVoiceListening(hideBanner = true)
            hdmiBarOverlay.visibility == View.VISIBLE -> closeHdmiBar()
            appsDrawerOverlay.visibility == View.VISIBLE -> closeAppsDrawer()
            isReorderMode -> exitReorderMode()
            isRecentsMode -> exitRecentsMode()
            activeTab == "football" && expandedMatchKey != null -> {
                val key = expandedMatchKey
                expandedMatchKey = null
                renderFootballGrid()
                footballGrid.post { footballGrid.findViewWithTag<View>(key)?.requestFocus() }
            }
            activeTab == "football" -> toggleFootballView()
            // Como é a tela inicial (HOME), mantém o usuário na launcher.
            else -> btnDiscover.requestFocus()
        }
    }

    // ------------------------------------------------------------------
    // UTILITÁRIOS DE SISTEMA
    // ------------------------------------------------------------------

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
            if (pkg != packageName) {
                recentPackages.remove(pkg)
                recentPackages.add(0, pkg)
                saveRecentPackages()
            }
            startActivitySafe(intent)
        } else {
            showToast("Não foi possível abrir o app.")
        }
    }

    private fun startActivitySafe(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            showToast("Ação indisponível neste aparelho.")
        }
    }

    private fun showToast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
