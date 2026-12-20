package com.joao.bravialauncher

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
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
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var dockContainer: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var sectionTitle: TextView
    private lateinit var weatherText: TextView

    private val prefs by lazy { getSharedPreferences("bravia_launcher_prefs", Context.MODE_PRIVATE) }
    private val recentPackages = mutableListOf<String>()

    // Ajuste estes pacotes para os que você quer sempre na tela inicial (fallback por nome se variar)
    private val defaultPinnedPackages = listOf(
        "com.disney.disneyplus",
        "com.globo.globotv",
        "com.claro.tvmais",
        "acr.browser.lightning", // Downloader / navegador se aplicável
        "com.google.android.youtube.tv"
    )

    private val hdmiInputs = listOf(
        "HDMI 1" to "com.sony.dtv.sc 입력1",
        "HDMI 2" to "HDMI 2",
        "HDMI 3" to "HDMI 3"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dockContainer = findViewById(R.id.dockContainer)
        contentContainer = findViewById(R.id.contentContainer)
        sectionTitle = findViewById(R.id.sectionTitle)
        weatherText = findViewById(R.id.weatherText)

        setupTopButtons()
        rebuildDock()
        loadWeather()
        loadTrending()
    }

    private fun setupTopButtons() {
        findViewById<Button>(R.id.btnDiscover)?.setOnClickListener { loadDiscover() }
        findViewById<Button>(R.id.btnTrending)?.setOnClickListener { loadTrending() }
        findViewById<Button>(R.id.btnRecent)?.setOnClickListener { showRecentApps() }
        findViewById<Button>(R.id.btnClearRam)?.setOnClickListener {
            Toast.makeText(this, "Limpando processos em segundo plano...", Toast.LENGTH_SHORT).show()
            rebuildDock()
        }
        findViewById<Button>(R.id.btnWifi)?.setOnClickListener {
            startActivitySafe(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        findViewById<Button>(R.id.btnSettings)?.setOnClickListener {
            startActivitySafe(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun getPinnedPackages(): MutableList<String> {
        val saved = prefs.getString("pinned_apps", null)
        if (saved == null) {
            val resolved = resolveInitialPinned()
            savePinnedPackages(resolved)
            return resolved.toMutableList()
        }
        return saved.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
    }

    private fun resolveInitialPinned(): List<String> {
        val installed = getLaunchableApps().map { it.activityInfo.packageName }.toSet()
        val matched = defaultPinnedPackages.filter { installed.contains(it) }.toMutableList()
        if (matched.isEmpty()) {
            // Se nenhum pacote padrão bater com o nome da Sony, pega até 4 apps de mídia/usuário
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
        dockContainer.removeAllViews()
        val pm = packageManager

        // 1. Entradas HDMI fixas (curtas e limpas)
        hdmiInputs.forEachIndexed { idx, (label, _) ->
            val card = createDockCard(
                title = label,
                iconDrawable = null,
                accentText = "HDMI ${idx + 1}",
                onClick = { openHdmiInput(idx + 1) },
                onLongClick = null
            )
            dockContainer.addView(card)
        }

        // 2. Apenas os apps fixados pelo usuário
        val pinned = getPinnedPackages()
        val launchableMap = getLaunchableApps().associateBy { it.activityInfo.packageName }

        pinned.forEach { pkg ->
            val resolveInfo = launchableMap[pkg] ?: return@forEach
            val label = resolveInfo.loadLabel(pm).toString()
            val icon = resolveInfo.loadIcon(pm)

            val card = createDockCard(
                title = label,
                iconDrawable = icon,
                accentText = null,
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
            dockContainer.addView(card)
        }

        // 3. Botão "+ Adicionar" para fixar novos apps na home
        dockContainer.addView(
            createDockCard(
                title = "Adicionar",
                iconDrawable = null,
                accentText = "+",
                onClick = { showAddAppDialog() },
                onLongClick = null
            )
        )

        // 4. Botão "Todos os apps" para abrir a gaveta completa fora da home
        dockContainer.addView(
            createDockCard(
                title = "Todos os apps",
                iconDrawable = null,
                accentText = "≡",
                onClick = { showAllAppsDialog() },
                onLongClick = null
            )
        )
    }

    private fun createDockCard(
        title: String,
        iconDrawable: android.graphics.drawable.Drawable?,
        accentText: String?,
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)?
    ): FrameLayout {
        val widthPx = dp(164)
        val heightPx = dp(104)
        val radiusPx = dp(18).toFloat()

        val card = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(widthPx, heightPx).apply {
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
            background = makeCardDrawable(focused = false, radiusPx = radiusPx)
        }

        val iconView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (iconDrawable != null) {
                setImageDrawable(iconDrawable)
            } else {
                setBackgroundColor(Color.parseColor("#1B2332"))
            }
        }
        card.addView(iconView)

        if (accentText != null) {
            val centerLabel = TextView(this).apply {
                text = accentText
                setTextColor(Color.WHITE)
                textSize = if (accentText.length <= 2) 30f else 18f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            card.addView(centerLabel)
        }

        // Faixa inferior sutil para legibilidade sem deixar bordas vazias
        val caption = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(3), dp(10), dp(4))
            setBackgroundColor(Color.parseColor("#B80B0F17"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }
        card.addView(caption)

        card.setOnFocusChangeListener { v, hasFocus ->
            v.background = makeCardDrawable(focused = hasFocus, radiusPx = radiusPx)
            val scale = if (hasFocus) 1.07f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        }
        card.setOnClickListener { onClick() }
        if (onLongClick != null) {
            card.setOnLongClickListener { onLongClick() }
        }
        return card
    }

    private fun makeCardDrawable(focused: Boolean, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.TRANSPARENT)
            setStroke(
                if (focused) dp(4) else dp(1),
                if (focused) Color.parseColor("#38BDF8") else Color.parseColor("#33FFFFFF")
            )
        }
    }

    private fun showAddAppDialog() {
        val pm = packageManager
        val apps = getLaunchableApps()
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }

        val labels = apps.map { it.loadLabel(pm).toString() }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Adicionar app à tela inicial")
            .setItems(labels) { _, which ->
                val pkg = apps[which].activityInfo.packageName
                val updated = getPinnedPackages().apply {
                    remove(pkg)
                    add(pkg)
                }
                savePinnedPackages(updated)
                rebuildDock()
                Toast.makeText(this, "Adicionado: ${labels[which]}", Toast.LENGTH_SHORT).show()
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
            .setItems(labels) { _, which ->
                launchPackage(apps[which].activityInfo.packageName)
            }
            .show()
    }

    private fun getLaunchableApps() =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            },
            0
        ).ifEmpty {
            packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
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
        sectionTitle.text = "RECENTES"
        contentContainer.removeAllViews()
        if (recentPackages.isEmpty()) {
            addInfoCard("Nenhum app aberto nesta sessão ainda.")
            return
        }
        val pm = packageManager
        recentPackages.forEach { pkg ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            addActionCard(label, "Abrir aplicativo") { launchPackage(pkg) }
        }
    }

    private fun loadTrending() {
        sectionTitle.text = "EM ALTA (PT-BR)"
        lifecycleScope.launch {
            val items = TmdbClient.fetchTrending()
            renderMediaList(items)
        }
    }

    private fun loadDiscover() {
        sectionTitle.text = "DESCUBRA"
        lifecycleScope.launch {
            val items = TmdbClient.fetchDiscover()
            renderMediaList(items)
        }
    }

    private fun renderMediaList(items: List<MediaItem>) {
        contentContainer.removeAllViews()
        if (items.isEmpty()) {
            addInfoCard("Configure sua chave TMDB em TmdbClient.kt para ver destaques e Descubra.")
            return
        }
        items.forEach { item ->
            val subtitle = buildString {
                append(item.genre)
                append(" • ★ ")
                append(item.rating)
                if (item.providerName.isNotEmpty()) append(" • ${item.providerName}")
            }
            addActionCard(item.title, subtitle) {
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
        }
    }

    private fun addInfoCard(text: String) {
        val tv = TextView(this).apply {
            this.text = text
            setTextColor(Color.LTGRAY)
            textSize = 15f
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        contentContainer.addView(tv)
    }

    private fun addActionCard(title: String, subtitle: String, onClick: () -> Unit) {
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
            setOnFocusChangeListener { v, hasFocus ->
                (v.background as? GradientDrawable)?.setStroke(
                    if (hasFocus) dp(2) else 0,
                    Color.parseColor("#38BDF8")
                )
            }
            setOnClickListener { onClick() }
        }
        box.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 2
        })
        box.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            maxLines = 1
        })
        contentContainer.addView(box)
    }

    private fun loadWeather() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val json = JSONObject(
                    URL("https://api.open-meteo.com/v1/forecast?latitude=-5.06&longitude=-42.46&current_weather=true").readText()
                )
                val temp = json.getJSONObject("current_weather").optDouble("temperature", 37.0)
                withContext(Dispatchers.Main) {
                    weatherText.text = "${temp.toInt()}°C • Altos, PI"
                }
            } catch (_: Exception) {
                // Mantém o texto atual em caso de falha de rede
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
