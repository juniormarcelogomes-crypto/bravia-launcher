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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity() {

    private var dockContainer: LinearLayout? = null
    private var contentContainer: LinearLayout? = null
    private var sectionTitle: TextView? = null
    private var weatherText: TextView? = null
    private var topBar: LinearLayout? = null
    private var utilitiesBar: LinearLayout? = null

    private var activeTab = "trending"
    private var discoverPage = 1
    private val discoverItems = mutableListOf<MediaItem>()
    private var trendingPage = 1
    private val trendingItems = mutableListOf<MediaItem>()
    private var isLoadingMedia = false

    private val prefs by lazy { getSharedPreferences("bravia_launcher_prefs", Context.MODE_PRIVATE) }
    private val recentPackages = mutableListOf<String>()
    private val posterCache = ConcurrentHashMap<String, Bitmap>()

    private val defaultPinnedPackages = listOf(
        "com.globo.globotv",
        "com.disney.disneyplus",
        "com.claro.tvmais",
        "com.google.android.youtube.tv"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dockContainer = findViewById(resources.getIdentifier("dockContainer", "id", packageName))
        contentContainer = findViewById(resources.getIdentifier("contentContainer", "id", packageName))
        sectionTitle = findViewById(resources.getIdentifier("sectionTitle", "id", packageName))
        weatherText = findViewById(resources.getIdentifier("weatherText", "id", packageName))
        topBar = findViewById(resources.getIdentifier("topBar", "id", packageName))

        setupTopFilters()
        setupTopUtilityBar()
        rebuildDock()
        loadWeather()
        loadTrending(reset = true)
    }

    private fun setupTopFilters() {
        val discoverId = resources.getIdentifier("btnDiscover", "id", packageName)
        val trendingId = resources.getIdentifier("btnTrending", "id", packageName)

        val btnDiscover = if (discoverId != 0) findViewById<Button?>(discoverId) else null
        val btnTrending = if (trendingId != 0) findViewById<Button?>(trendingId) else null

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

    private fun setupTopUtilityBar() {
        val barParent = topBar ?: return
        utilitiesBar?.let { (it.parent as? ViewGroup)?.removeView(it) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#CC0F172A"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(18)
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
                    if (isHdmi) dp(56) else dp(38),
                    dp(34)
                ).apply {
                    if (idx < actions.lastIndex) marginEnd = dp(6)
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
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
                    cornerRadius = dp(12).toFloat()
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
        val w = if (kind == "hdmi") dp(56) else dp(38)
        val h = dp(34)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        when (kind) {
            "recent" -> {
                val r = dp(8).toFloat()
                canvas.drawCircle(w / 2f, h / 2f, r, paint)
                canvas.drawLine(w / 2f, h / 2f, w / 2f, h / 2f - r * 0.55f, paint)
                canvas.drawLine(w / 2f, h / 2f, w / 2f + r * 0.45f, h / 2f, paint)
            }
            "ram" -> {
                val rect = RectF(w / 2f - dp(8), h / 2f - dp(8), w / 2f + dp(8), h / 2f + dp(8))
                canvas.drawRoundRect(rect, dp(3).toFloat(), dp(3).toFloat(), paint)
                canvas.drawLine(w / 2f - dp(4), h / 2f, w / 2f + dp(4), h / 2f, paint)
            }
            "wifi" -> {
                val cx = w / 2f
                val cy = h / 2f + dp(5)
                canvas.drawArc(RectF(cx - dp(10), cy - dp(14), cx + dp(10), cy + dp(6)), 215f, 110f, false, paint)
                canvas.drawArc(RectF(cx - dp(6), cy - dp(9), cx + dp(6), cy + dp(3)), 215f, 110f, false, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, dp(2).toFloat(), paint)
            }
            "config" -> {
                canvas.drawCircle(w / 2f, h / 2f, dp(7).toFloat(), paint)
                canvas.drawCircle(w / 2f, h / 2f, dp(3).toFloat(), paint)
            }
            "hdmi" -> {
                val rect = RectF(dp(8).toFloat(), dp(9).toFloat(), (w - dp(8)).toFloat(), (h - dp(9)).toFloat())
                canvas.drawRoundRect(rect, dp(4).toFloat(), dp(4).toFloat(), paint)
                paint.style = Paint.Style.FILL
                paint.textSize = dp(9).toFloat()
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("HDMI", w / 2f, h / 2f + dp(3), paint)
            }
        }
        return BitmapDrawable(resources, bmp)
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
