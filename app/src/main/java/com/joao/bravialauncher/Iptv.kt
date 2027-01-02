package com.joao.bravialauncher

import android.app.Activity
import android.view.Window
import android.view.View
import android.view.KeyEvent
import android.view.Gravity
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread
import androidx.media3.common.MediaItem as PlayerItem

data class IptvChannel(val name: String, val url: String, val tvgId: String = "")

object Iptv {
    @Volatile private var channels: Map<String, List<IptvChannel>> = emptyMap()
    private val quality = Regex("\\b(fhd|uhd|hd|sd|4k|h265|hevc|br)\\b")

    private fun prefs(c: Context) = c.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    // Ignora "BR:", "[ALT]", "(...)", qualidade e espaços: "CAZE TV FHD [ALT]" = "CazéTV"
    private val extras = Regex("\\[.*?]|\\(.*?\\)|^\\s*\\w{2,3}\\s*[:|]")
    private fun key(name: String) = FootballRepository.normName(name.replace(extras, " "))
        .replace(quality, " ").replace(" ", "")

    private var app: Context? = null
    private val noise = Regex("(?i)\\b(full ?hd|h ?265|h ?264|1080p?|720p?|50 ?fps|60 ?fps|4k)\\b")
    private fun compact(name: String) = key(name.replace(noise, " "))

    /** Sugestão automática pelo nome; ESPN 2, 3 e 4 não entram em "ESPN". */
    private fun suggest(station: String): List<IptvChannel> {
        val k = compact(station)
        if (k.isEmpty()) return emptyList()
        val all = channels.values.flatten()
        val byName = all.filter {
            val n = compact(it.name)
            val at = n.indexOf(k)
            at >= 0 && n.getOrNull(at + k.length)?.let { c -> c in '2'..'9' } != true &&
                !(k == "globo" && (n.startsWith("globonews") || n.startsWith("globoplay")))
        }
        // Mesmo tvg-id = mesmo canal, ainda que o nome seja diferente
        val ids = byName.map { it.tvgId }.filter { it.isNotEmpty() }.toSet()
        return (byName + all.filter { it.tvgId in ids }).distinctBy { it.url }
    }

    /** O que a pessoa marcou; sem marcação (ou lista nova sem esses nomes), a sugestão. */
    private fun linked(station: String): List<IptvChannel> {
        val saved = app?.let { prefs(it).getStringSet("map_" + compact(station), null) }
            ?: return suggest(station)
        val found = channels.values.flatten().filter { it.name in saved }
        return if (found.isEmpty() && saved.isNotEmpty()) suggest(station) else found
    }

    private fun quality(name: String): Int {
        val n = name.uppercase()
        return when {
            "4K" in n || "UHD" in n -> 0
            "FHD" in n || "FULL" in n || "1080" in n -> 1
            "HD" in n || "720" in n -> 2
            else -> 3
        }
    }

    fun find(guide: List<String>): List<IptvChannel> =
        guide.flatMap { linked(it) }.distinctBy { it.url }.sortedBy { quality(it.name) }

    private fun showStations(a: Activity, guide: List<String>, onDone: () -> Unit) {
        val common = listOf("ESPN", "SporTV", "Premiere", "Globo", "CazéTV", "SportyNet", "Xsports", "TNT")
        val stations = (guide + common).distinctBy { compact(it) }.filter { !it.endsWith("+") }
        panel(a, "Canais por emissora", stations.map { st ->
            row(a, listOf(chip(a, "$st  (${linked(st).size})") { showChannels(a, st, onDone) }))
        })
    }

    private fun showChannels(a: Activity, station: String, onDone: () -> Unit) {
        val chosen = linked(station).map { it.name }.toMutableSet()
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val search = EditText(a).apply {
            hint = "Buscar outro canal na lista"
            setSingleLine()
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        fun fill(query: String) {
            list.removeAllViews()
            val q = compact(query)
            val found = if (q.isEmpty()) suggest(station) else channels.values.flatten().filter { q in compact(it.name) }
            val names = (chosen.toList() + found.map { it.name }).distinct().take(60)
            names.forEach { name ->
                var view: TextView? = null
                view = chip(a, name) {
                    if (!chosen.remove(name)) chosen.add(name)
                    view?.isSelected = name in chosen
                    prefs(a).edit().putStringSet("map_" + compact(station), chosen.toSet()).apply()
                    onDone()
                }
                view.isSelected = name in chosen
                view.background = shape(a, if (name in chosen) "#3B82F6" else "#1FFFFFFF")
                list.addView(row(a, listOf(view)))
            }
        }
        fill("")
        val go = chip(a, "Buscar") { fill(search.text.toString()) }
        val auto = chip(a, "Voltar ao automático") {
            prefs(a).edit().remove("map_" + compact(station)).apply()
            chosen.clear()
            chosen.addAll(suggest(station).map { it.name })
            fill("")
            onDone()
        }
        panel(a, station, listOf(search, row(a, listOf(go, auto)), list))
    }

    /** Aviso no card quando nenhum canal é encontrado. */
    fun diagnose(guide: List<String>): String {
        val all = channels.values.flatten()
        val keys = guide.map { key(it) }.filter { it.isNotEmpty() }
        val similar = all.filter { c -> keys.any { it in key(c.name) } }.take(4)
        return "IPTV: ${all.size} canais lidos, nenhum para ${guide.joinToString()}" +
            if (similar.isEmpty()) "" else "\nParecidos: " + similar.joinToString(" | ") { it.name }
    }

    /** Chamar fora da thread principal. Devolve quantos canais foram lidos. */
    private fun download(url: String): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 20000
        val map = HashMap<String, MutableList<IptvChannel>>()
        var total = 0
        try {
            var name: String? = null
            var id = ""
            conn.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("#EXTINF")) {
                        name = line.substringAfterLast(",").trim()
                        id = line.substringAfter("tvg-id=\"", "").substringBefore("\"")
                    } else if (line.startsWith("http")) {
                        val n = name
                        name = null
                        // Filmes e séries ficam de fora para poupar memória
                        if (n == null || "/movie/" in line || "/series/" in line) continue
                        map.getOrPut(key(n)) { mutableListOf() }.add(IptvChannel(n, line.trim(), id))
                        total++
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (total > 0) channels = map
        return total
    }

    fun load(c: Context, onDone: () -> Unit) {
        app = c.applicationContext
        val url = prefs(c).getString("url", null) ?: return
        if (channels.isNotEmpty()) return
        thread {
            if (runCatching { download(url) }.getOrDefault(0) > 0) onDone()
            else (c as? Activity)?.let { a ->
                a.runOnUiThread { Toast.makeText(a, "Lista IPTV não carregou", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun Context.px(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun shape(c: Context, fill: String, stroke: String = "#00000000") = GradientDrawable().apply {
        cornerRadius = c.px(12).toFloat()
        setColor(Color.parseColor(fill))
        setStroke(c.px(2), Color.parseColor(stroke))
    }

    private fun chip(c: Context, label: String, onClick: () -> Unit) = TextView(c).apply {
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(c.px(14), c.px(10), c.px(14), c.px(10))
        isFocusable = true
        fun paint() {
            background = shape(c, if (isSelected) "#3B82F6" else "#1FFFFFFF", if (isFocused) "#FFFFFF" else "#00000000")
        }
        setOnFocusChangeListener { _, _ -> paint() }
        setOnClickListener { onClick(); paint() }
        paint()
    }

    private fun select(chips: List<TextView>, index: Int) = chips.forEachIndexed { i, v ->
        v.isSelected = i == index
        v.background = shape(v.context, if (i == index) "#3B82F6" else "#1FFFFFFF", if (v.isFocused) "#FFFFFF" else "#00000000")
    }

    private fun row(c: Context, views: List<View>) = LinearLayout(c).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(c.px(4), c.px(4), c.px(4), c.px(4)) }) }
    }

    private fun panel(c: Context, title: String, views: List<View>): Dialog {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.px(20), c.px(18), c.px(20), c.px(18))
            addView(TextView(c).apply {
                text = title
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(c.px(4), 0, 0, c.px(10))
            })
            views.forEach { addView(it) }
        }
        return Dialog(c).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(ScrollView(c).apply { background = shape(c, "#F20F172A"); addView(box) })
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            show()
            window?.setLayout(c.px(460), -2)
        }
    }

    /** Fonte do botão Assistir quando o jogo tem YouTube e canal na lista. */
    fun preferIptv(c: Context) = prefs(c).getBoolean("prefer_iptv", false)

    fun showSettings(a: Activity, guide: List<String>, onDone: () -> Unit) {
        app = a.applicationContext
        val p = prefs(a)
        fun field(hint: String, key: String, type: Int = InputType.TYPE_TEXT_VARIATION_URI) =
            EditText(a).apply {
                this.hint = hint
                setSingleLine()
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#94A3B8"))
                inputType = InputType.TYPE_CLASS_TEXT or type
                setText(p.getString(key, ""))
            }
        val link = field("Link M3U ou M3U8", "link")
        val host = field("Servidor, ex.: http://site.com:80", "host")
        val user = field("Usuário", "user")
        val pass = field("Senha", "pass", InputType.TYPE_TEXT_VARIATION_PASSWORD)

        var useLink = p.getString("link", "").orEmpty().isNotEmpty() || p.getString("host", "").orEmpty().isEmpty()
        val modes = mutableListOf<TextView>()
        fun showMode() {
            select(modes, if (useLink) 0 else 1)
            link.visibility = if (useLink) View.VISIBLE else View.GONE
            listOf(host, user, pass).forEach { it.visibility = if (useLink) View.GONE else View.VISIBLE }
        }
        modes += chip(a, "Link M3U") { useLink = true; showMode() }
        modes += chip(a, "Usuário e senha") { useLink = false; showMode() }
        showMode()

        val values = listOf(10, 25, 40)
        var delay = p.getInt("delay", 25)
        val delays = mutableListOf<TextView>()
        values.forEach { v -> delays += chip(a, "$v s") { delay = v; select(delays, values.indexOf(v)) } }
        select(delays, values.indexOf(delay))

        // Vale na hora, sem precisar testar a lista de novo
        val backups = mutableListOf<TextView>()
        fun setBackup(on: Boolean) {
            p.edit().putBoolean("prefer_iptv", on).apply()
            select(backups, if (on) 1 else 0)
            onDone()
        }
        backups += chip(a, "YouTube primeiro") { setBackup(false) }
        backups += chip(a, "IPTV primeiro") { setBackup(true) }
        select(backups, if (preferIptv(a)) 1 else 0)
        val backupTitle = TextView(a).apply {
            text = "Botão Assistir usa"
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(a.px(4), a.px(8), 0, 0)
        }

        var dialog: Dialog? = null
        val save = chip(a, "Testar e salvar") {
            fun v(e: EditText) = e.text.toString().trim()
            fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
            p.edit().putInt("delay", delay).apply()
            val url = if (useLink) v(link)
            else "${v(host).trimEnd('/')}/get.php?username=${enc(v(user))}&password=${enc(v(pass))}&type=m3u_plus&output=m3u8"
            val savedLink = if (useLink) v(link) else ""
            val h = v(host); val u = v(user); val s = v(pass)
            dialog?.dismiss()
            Toast.makeText(a, "Carregando a lista…", Toast.LENGTH_SHORT).show()
            thread {
                val n = runCatching { download(url) }.getOrDefault(0)
                // Só troca a lista salva se a nova carregar
                if (n > 0) p.edit().putString("url", url).putString("link", savedLink)
                    .putString("host", h).putString("user", u).putString("pass", s).apply()
                a.runOnUiThread {
                    val msg = if (n > 0) "$n canais salvos" else "Não foi possível carregar a lista"
                    Toast.makeText(a, msg, Toast.LENGTH_LONG).show()
                    if (n > 0) onDone()
                }
            }
        }
        val delayTitle = TextView(a).apply {
            text = "Atraso"
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(a.px(4), a.px(8), 0, 0)
        }
        dialog = panel(a, "Lista IPTV · v1.6 · ${channels.values.sumOf { it.size }} canais", listOf(row(a, modes), link, host, user, pass, delayTitle, row(a, delays), backupTitle, row(a, backups), row(a, listOf(chip(a, "Canais") { showStations(a, guide, onDone) }, save))))
    }

    /** Abre o primeiro (melhor qualidade); os outros ficam nas setas do player. */
    fun play(c: Context, list: List<IptvChannel>) {
        c.startActivity(
            Intent(c, PlayerActivity::class.java)
                .putExtra("urls", list.map { it.url }.toTypedArray())
                .putExtra("names", list.map { it.name }.toTypedArray())
                .putExtra("delay", prefs(c).getInt("delay", 25))
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private var errors = 0
    private var index = -1
    private var zap: ((Int) -> Unit)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            errors = 0
            zap?.invoke(step)
        }
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStart() {
        super.onStart()
        val urls = intent.getStringArrayExtra("urls") ?: return finish()
        val delayMs = intent.getIntExtra("delay", 25) * 1000
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(delayMs, delayMs + 10_000, 3_000, 8_000)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .build()
        val p = ExoPlayer.Builder(this).setLoadControl(load).build()
        val names = intent.getStringArrayExtra("names") ?: urls
        fun open(i: Int) {
            index = Math.floorMod(i, urls.size)
            Toast.makeText(this, "${names[index]}  (${index + 1}/${urls.size})", Toast.LENGTH_SHORT).show()
            p.setMediaItem(
                PlayerItem.Builder().setUri(urls[index])
                    .setLiveConfiguration(
                        PlayerItem.LiveConfiguration.Builder().setTargetOffsetMs(delayMs.toLong()).build()
                    ).build()
            )
            p.prepare()
            p.play()
        }
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Tenta o link reserva; desiste depois de algumas falhas
                if (++errors <= 5) open(index + 1)
                else Toast.makeText(this@PlayerActivity, "Canal indisponível", Toast.LENGTH_LONG).show()
            }
        })
        setContentView(PlayerView(this).apply { player = p; useController = false; keepScreenOn = true })
        player = p
        errors = 0
        zap = { open(index + it) }
        open(if (index >= 0) index else 0)
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
