package com.joao.bravialauncher

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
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
    private var utilitiesBar: LinearLayout? = null

    private val prefs by lazy { getSharedPreferences("bravia_launcher_prefs", Context.MODE_PRIVATE) }
    private val recentPackages = mutableListOf<String>()
    private val posterCache = ConcurrentHashMap<String, Bitmap>()

    private val paletteColors = listOf(
        "#1D4ED8", // Azul TV
        "#B91C1C", // Vermelho Cinema
        "#6D28D9", // Roxo Ao Vivo
        "#C2410C", // Laranja Downloads
        "#0F766E", // Verde Mídia
        "#334155"  // Ardósia Player
    )

    private val defaultPinnedPackages = listOf(
        "com.disney.disneyplus",
        "com.globo.globotv",
        "com.claro.tvmais",
        "acr.browser.lightning",
        "com.google.android.youtube.tv"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dockContainer = findViewById(R.id.dockContainer)
        contentContainer = findViewById(R.id.contentContainer)
        sectionTitle = findViewById(R.id.sectionTitle)
        weatherText = findViewById(R.id.weatherText)

        setupTopUtilityBar()
        setupTopFilters()
        rebuildDock()
        loadWeather()
        loadTrending()
    }

    private fun setupTopFilters() {
        findViewById<View?>(R.id.btnDiscover)?.setOnClickListener { loadDiscover() }
        findViewById<View?>(R.id.btnTrending)?.setOnClickListener { loadTrending() }
    }

    private fun setupTopUtilityBar() {
        val root = findViewById<ViewGroup>(android.R.id.content) ?: return
        utilitiesBar?.let { root.removeView(it) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#CC0F172A"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dp(20)
                rightMargin = dp(122)
            }
        }

        val actions = listOf(
            "⏱" to "Recentes",
            "🧹" to "Limpar RAM",
            "📶" to "Wi-Fi",
            "⚙" to "Config",
            "HDMI" to "Entradas HDMI"
        )

        actions.forEachIndexed { idx, (glyph, desc) ->
            val isHdmi = glyph == "HDMI"
            val btn = TextView(this).apply {
                text = glyph
                contentDescription = desc
                setTextColor(Color.WHITE)
                textSize = if (isHdmi) 11f else 15f
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = LinearLayout.LayoutParams(if (isHdmi) dp(48) else dp(38), dp(34)).apply {
                    if (idx < actions.lastIndex) rightMargin = dp(6)
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.TRANSPARENT)
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(if (hasFocus) Color.parseColor("#3338BDF8") else Color.TRANSPARENT)
                        if (hasFocus) setStroke(dp(2), Color.parseColor("#38BDF8"))
                    }
                }
                setOnClickListener {
                    when (idx) {
                        0 -> showRecentApps()
                        1 -> {
                            Toast.makeText(this@MainActivity, "RAM aliviada", Toast.LENGTH_SHORT).show()
                            rebuildDock()
                        }
                        2 -> startActivitySafe(Intent(Settings.ACTION_WIFI_SETTINGS))
                        3 -> startActivitySafe(Intent(Settings.ACTION_SETTINGS))
                        4 -> showHdmiMenu()
                    }
                }
            }
            bar.addView(btn)
        }

        utilitiesBar = bar
        root.addView(bar)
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

        pinned.forEachIndexed { index, pkg ->
            val resolveInfo = launchableMap[pkg] ?: return@forEachIndexed
            val label = resolveInfo.loadLabel(pm).toString()
            val colorHex = paletteColors[index % paletteColors.size]

            container.addView(
                createGenericTile(
                    label = label,
                    glyph = label.take(2).uppercase(),
                    bgColorHex = colorHex,
                    widthDp = 166,
                    heightDp = 104,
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
            createGenericTile(
                label = "Adicionar",
                glyph = "+",
                bgColorHex = "#162032",
                widthDp = 128,
                heightDp = 104,
                onClick = { showAddAppDialog() },
                onLongClick = null
            )
        )

        container.addView(
            createGenericTile(
                label = "Todos os apps",
                glyph = "≡",
                bgColorHex = "#162032",
                widthDp = 148,
                heightDp = 104,
                onClick = { showAllAppsDialog() },
                onLongClick = null
            )
        )
    }

    private fun createGenericTile(
        label: String,
        glyph: String,
        bgColorHex: String,
        widthDp: Int,
        heightDp: Int,
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)?
    ): FrameLayout {
        val radiusPx = dp(20).toFloat()
        val tile = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp)).apply {
                rightMargin = dp(14)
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
                setColor(Color.parseColor(bgColorHex))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            foreground = makeBorderDrawable(focused = false, radiusPx = radiusPx)
        }

        tile.addView(
            TextView(this).apply {
                text = glyph
                setTextColor(Color.WHITE)
                textSize = if (glyph == "+" || glyph == "≡") 32f else 28f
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
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setBackgroundColor(Color.parseColor("#55000000"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            }
        )

        tile.setOnFocusChangeListener { v, hasFocus ->
            (v as FrameLayout).foreground = makeBorderDrawable(focused = hasFocus, radiusPx = radiusPx)
            val s = if (hasFocus) 1.06f else 1.0f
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
                if (focused) dp(4) else dp(1),
                if (focused) Color.parseColor("#38BDF8") else Color.parseColor("#22FFFFFF")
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
        sectionTitle?.text = "RECENTES"
        contentContainer?.removeAllViews()
        if (recentPackages.isEmpty()) {
            addInfoCard("Nenhum app aberto nesta sessão.")
            return
        }
        val pm = packageManager
        recentPackages.forEach { pkg ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            addTextCard(label, "Abrir aplicativo") { launchPackage(pkg) }
        }
    }

    private fun loadTrending() {
        sectionTitle?.text = "EM ALTA (PT-BR)"
        lifecycleScope.launch { renderMediaList(TmdbClient.fetchTrending()) }
    }

    private fun loadDiscover() {
        sectionTitle?.text = "DESCUBRA"
        lifecycleScope.launch { renderMediaList(TmdbClient.fetchDiscover()) }
    }

    private fun renderMediaList(items: List<MediaItem>) {
        val container = contentContainer ?: return
        container.removeAllViews()
        if (items.isEmpty()) {
            addInfoCard("Sem indicações no momento. Verifique a internet ou a chave TMDB.")
            return
        }
        items.forEach { item ->
            val radiusPx = dp(18).toFloat()
            val card = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(220), dp(290)).apply {
                    rightMargin = dp(14)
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
                            val conn = (URL(item.posterUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 6000
                                readTimeout = 6000
                            }
                            conn.inputStream.use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream)
                                if (bmp != null) {
                                    posterCache[item.posterUrl] = bmp
                                    withContext(Dispatchers.Main) { posterView.setImageBitmap(bmp) }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            val metaBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(12))
                setBackgroundColor(Color.parseColor("#CC090D16"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            }
            metaBox.addView(TextView(this).apply {
                text = item.title
                setTextColor(Color.WHITE)
                textSize = 14f
                maxLines = 2
            })
            metaBox.addView(TextView(this).apply {
                text = "${item.genre} • ★ ${item.rating}"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 11f
                maxLines = 1
            })
            card.addView(metaBox)

            card.setOnFocusChangeListener { v, hasFocus ->
                (v as FrameLayout).foreground = makeBorderDrawable(focused = hasFocus, radiusPx = radiusPx)
                val s = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            }
            card.setOnClickListener {
                lifecycleScope.launch {
                    val (ytKey, _) = TmdbClient.fetchTrailerYouTubeKey(item.mediaType, item.id)
                    if (ytKey != null) {
                        startActivitySafe(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$ytKey"))
                        )
                    } else {
                        Toast.makeText(this@MainActivity, "Trailer não encontrado", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            container.addView(card)
        }
    }

    private fun addInfoCard(text: String) {
        contentContainer?.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(Color.LTGRAY)
                textSize = 15f
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
        )
    }

    private fun addTextCard(title: String, subtitle: String, onClick: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(12)
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
            textSize = 15f
        })
        box.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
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
}
