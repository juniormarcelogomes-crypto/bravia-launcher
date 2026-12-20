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
        val contentRoot = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (bgLayer != null) return

        val img = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.55f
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
                    Color.parseColor("#44090D16"),
                    Color.parseColor("#66090D16"),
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

        btnDiscover = if (discoverId != 0) findViewById(discoverId) else null
        btnTrending = if (trendingId != 0) findViewById(trendingId) else null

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
            val scale = if (focused) 1.03f else 1.0f
            btn.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
        }

        fun refreshTabs() {
            applyPillStyle(btnDiscover, activeTab == "discover", btnDiscover?.isFocused == true)
            applyPillStyle(btnTrending, activeTab == "trending", btnTrending?.isFocused == true)
        }

        btnDiscover?.setOnFocusChangeListener { _, _ -> refreshTabs() }
        btnTrending?.setOnFocusChangeListener { _, _ -> refreshTabs() }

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

        refreshTabs()
    }

    private fun setupFlamengoCard() {
        val anchor = weatherText ?: return
        val parent = anchor.parent as? ViewGroup ?: return
        if (flamengoCard != null) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(4), dp(11), dp(4))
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
            }
            visibility