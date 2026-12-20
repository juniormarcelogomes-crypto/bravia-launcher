package com.joao.bravialauncher

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var txtWeather: TextView
    private lateinit var txtSectionTitle: TextView
    private lateinit var trendingContainer: LinearLayout
    private lateinit var dockContainer: LinearLayout

    private val hdmiInputs = listOf(
        "HDMI 1" to "com.sony.dtv.tvinput.external/.TvInputService",
        "HDMI 2" to "com.sony.dtv.tvinput.external/.TvInputService",
        "HDMI 3" to "com.sony.dtv.tvinput.external/.TvInputService"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtWeather = findViewById(R.id.txtWeather)
        txtSectionTitle = findViewById(R.id.txtSectionTitle)
        trendingContainer = findViewById(R.id.trendingContainer)
        dockContainer = findViewById(R.id.dockContainer)

        setupTopButtons()
        buildDock()
        loadWeather()
        loadTrending()
    }

    private fun setupTopButtons() {
        findViewById<Button>(R.id.btnDiscover).setOnClickListener {
            openProviderFilterDialog()
        }
        findViewById<Button>(R.id.btnRecents).setOnClickListener {
            openRecentsDialog()
        }
        findViewById<Button>(R.id.btnCleanRam).setOnClickListener {
            cleanBackgroundRam()
        }
        findViewById<Button>(R.id.btnWifi).setOnClickListener {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun loadWeather() {
        lifecycleScope.launch {
            txtWeather.text = WeatherClient.getAltosTemp()
        }
    }

    private fun loadTrending() {
        txtSectionTitle.text = "EM ALTA (PT-BR)"
        lifecycleScope.launch {
            val items = TmdbClient.fetchTrending()
            renderMediaCards(items)
        }
    }

    private fun openProviderFilterDialog() {
        val options = arrayOf(
            "Todos (Netflix, Prime, Globoplay)",
            "Netflix",
            "Prime Video",
            "Globoplay"
        )
        val ids = arrayOf("8|119|307", "8", "119", "307")

        AlertDialog.Builder(this)
            .setTitle("Descubra — Catálogo BR")
            .setItems(options) { _, which ->
                txtSectionTitle.text = "DESCOBRA • ${options[which].uppercase()}"
                lifecycleScope.launch {
                    val items = TmdbClient.fetchDiscover(ids[which])
                    renderMediaCards(items)
                }
            }
            .show()
    }

    private fun renderMediaCards(items: List<MediaItem>) {
        trendingContainer.removeAllViews()
        if (items.isEmpty()) {
            val tv = TextView(this).apply {
                text = "Configure sua chave TMDB em TmdbClient.kt para ver destaques e Descubra."
                setTextColor(Color.parseColor("#9AA4B2"))
                textSize = 15f
            }
            trendingContainer.addView(tv)
            return
        }

        for (item in items) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(18, 16, 18, 16)
                setBackgroundColor(Color.parseColor("#161C28"))
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = LinearLayout.LayoutParams(300, LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    rightMargin = 16
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.scaleX = if (hasFocus) 1.05f else 1.0f
                    v.scaleY = if (hasFocus) 1.05f else 1.0f
                    v.setBackgroundColor(
                        Color.parseColor(if (hasFocus) "#243047" else "#161C28")
                    )
                }
                setOnClickListener {
                    onMediaCardClicked(item)
                }
            }

            val title = TextView(this).apply {
                text = item.title
                setTextColor(Color.WHITE)
                textSize = 17f
                maxLines = 2
            }

            val meta = TextView(this).apply {
                val providerInfo = if (item.providerName.isNotEmpty()) " • ${item.providerName}" else ""
                val audioTag = if (item.isBrazilianAudioLikely) "PT-BR provável" else "Verificar áudio"
                text = "${item.genre} • ★ ${item.rating}$providerInfo\n$audioTag"
                setTextColor(Color.parseColor("#9AA4B2"))
                textSize = 13f
                setPadding(0, 12, 0, 0)
            }

            card.addView(title)
            card.addView(meta)
            trendingContainer.addView(card)
        }
    }

    private fun onMediaCardClicked(item: MediaItem) {
        lifecycleScope.launch {
            val (ytKey, isPtBr) = TmdbClient.fetchTrailerYouTubeKey(item.mediaType, item.id)
            val audioNote = if (isPtBr) "Trailer em PT-BR" else "Trailer original (sem PT-BR no TMDB)"
            val providerText = if (item.providerName.isNotEmpty()) item.providerName else "Não listado no BR"

            val msg = "Título: ${item.title}\nStreaming BR: $providerText\n$audioNote\n\nAbrir trailer no TizenTube?"
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Detalhes")
                .setMessage(msg)
                .setPositiveButton("Abrir TizenTube") { _, _ ->
                    openTrailerInTizenTube(item.title, ytKey)
                }
                .setNegativeButton("Fechar", null)
                .show()
        }
    }

    private fun openTrailerInTizenTube(title: String, ytKey: String?) {
        val uri = if (ytKey != null) {
            Uri.parse("https://www.youtube.com/watch?v=$ytKey")
        } else {
            Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode("$title trailer oficial dublado")}")
        }

        val tizenPackages = listOf(
            "org.tizentube.tv",
            "com.tizentube.android",
            "dev.tizentube.app"
        )

        for (pkg in tizenPackages) {
            val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(pkg)
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                return
            }
        }

        // Fallback para app de vídeo/YouTube disponível na TV
        val fallback = Intent(Intent.ACTION_VIEW, uri)
        if (fallback.resolveActivity(packageManager) != null) {
            startActivity(fallback)
        } else {
            Toast.makeText(this, "Instale o TizenTube para reproduzir trailers.", Toast.LENGTH_LONG).show()
        }
    }

    private fun buildDock() {
        dockContainer.removeAllViews()

        // Entradas HDMI
        for ((label, _) in hdmiInputs) {
            dockContainer.addView(createDockTile(label, null) {
                openTvSettingsOrInputs()
            })
        }

        // Apps instalados (Leanback + Launcher)
        val pm = packageManager
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val resolveInfos = pm.queryIntentActivities(leanbackIntent, PackageManager.MATCH_ALL)

        val apps = resolveInfos
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }

        for (info in apps) {
            val pkg = info.activityInfo.packageName
            val label = info.loadLabel(pm).toString()
            val icon = try {
                info.loadIcon(pm)
            } catch (_: Exception) {
                null
            }

            dockContainer.addView(createDockTile(label, icon) {
                val launchIntent = pm.getLeanbackLaunchIntentForPackage(pkg)
                    ?: pm.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    startActivity(launchIntent)
                } else {
                    Toast.makeText(this, "Não foi possível abrir $label", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }

    private fun createDockTile(label: String, icon: android.graphics.drawable.Drawable?, onClick: () -> Unit): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(14, 10, 14, 10)
            setBackgroundColor(Color.parseColor("#161C28"))
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(156, LinearLayout.LayoutParams.MATCH_PARENT).apply {
                rightMargin = 12
            }
            setOnFocusChangeListener { v, hasFocus ->
                v.scaleX = if (hasFocus) 1.08f else 1.0f
                v.scaleY = if (hasFocus) 1.08f else 1.0f
                v.setBackgroundColor(
                    Color.parseColor(if (hasFocus) "#243047" else "#161C28")
                )
            }
            setOnClickListener { onClick() }

            val img = ImageView(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(42, 42)
                if (icon != null) setImageDrawable(icon)
            }
            val tv = TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 11f
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(0, 6, 0, 0)
            }
            addView(img)
            addView(tv)
        }
    }

    private fun openTvSettingsOrInputs() {
        val candidates = listOf(
            Intent("com.sony.dtv.action.INPUT_PICKER"),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                return
            }
        }
    }

    private fun cleanBackgroundRam() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val beforeInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(beforeInfo)

        val running = am.runningAppProcesses ?: emptyList()
        for (proc in running) {
            if (proc.processName != packageName) {
                try {
                    am.killBackgroundProcesses(proc.processName)
                } catch (_: Exception) {
                }
            }
        }

        val afterInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(afterInfo)
        val freedMb = ((afterInfo.availMem - beforeInfo.availMem) / (1024 * 1024)).coerceAtLeast(0)
        val freeTotalMb = afterInfo.availMem / (1024 * 1024)
        Toast.makeText(
            this,
            "RAM limpa (+${freedMb} MB liberados • ${freeTotalMb} MB livres)",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun openRecentsDialog() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val procs = am.runningAppProcesses
            ?.map { it.processName }
            ?.filter { it != packageName }
            ?.distinct()
            ?.take(12)
            ?: emptyList()

        if (procs.isEmpty()) {
            Toast.makeText(this, "Sem processos recentes listáveis pelo Android 9.", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Recentes em execução")
            .setItems(procs.toTypedArray()) { _, which ->
                val pkg = procs[which].substringBefore(":")
                val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
                    ?: packageManager.getLaunchIntentForPackage(pkg)
                if (intent != null) startActivity(intent)
            }
            .show()
    }
}
