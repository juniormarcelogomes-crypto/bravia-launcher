package com.joao.bravialauncher

import android.app.Activity
import android.app.AlertDialog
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

data class IptvChannel(val name: String, val url: String)

object Iptv {
    @Volatile private var channels: Map<String, List<IptvChannel>> = emptyMap()
    private val quality = Regex("\\b(fhd|uhd|hd|sd|4k|h265|hevc|br)\\b")

    private fun prefs(c: Context) = c.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    private fun key(name: String) =
        FootballRepository.normName(name).replace(quality, " ").trim().replace("  ", " ")

    /** Canais da lista para o primeiro canal do guia que existir nela (FHD primeiro). */
    fun find(guide: List<String>): List<IptvChannel> {
        for (g in guide) {
            val k = key(g)
            val found = channels[k] ?: channels["$k 1"]
                ?: if (k == "globo") channels.entries.firstOrNull { it.key.startsWith("globo ") }?.value else null
            if (found != null) return found.sortedBy {
                val n = it.name.uppercase()
                if ("FHD" in n) 0 else if ("HD" in n) 1 else 2
            }
        }
        return emptyList()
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
            conn.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("#EXTINF")) name = line.substringAfterLast(",").trim()
                    else if (line.startsWith("http")) {
                        val n = name
                        name = null
                        // Filmes e séries ficam de fora para poupar memória
                        if (n == null || "/movie/" in line || "/series/" in line) continue
                        map.getOrPut(key(n)) { mutableListOf() }.add(IptvChannel(n, line.trim()))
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
        val url = prefs(c).getString("url", null) ?: return
        if (channels.isNotEmpty()) return
        thread { if (runCatching { download(url) }.getOrDefault(0) > 0) onDone() }
    }

    fun showSettings(a: Activity, onDone: () -> Unit) {
        val p = prefs(a)
        fun field(hint: String, key: String, type: Int = InputType.TYPE_TEXT_VARIATION_URI) =
            EditText(a).apply {
                this.hint = hint
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or type
                setText(p.getString(key, ""))
            }
        val link = field("Link M3U (ou preencha os 3 campos abaixo)", "link")
        val host = field("Servidor, ex.: http://site.com:80", "host")
        val user = field("Usuário", "user")
        val pass = field("Senha", "pass", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val delays = listOf("Baixo atraso (10 s)" to 10, "Equilibrado (25 s)" to 25, "Estável (40 s)" to 40)
        var pos = delays.indexOfFirst { it.second == p.getInt("delay", 25) }.coerceAtLeast(0)
        val delay = Button(a).apply {
            text = delays[pos].first
            setOnClickListener {
                pos = (pos + 1) % delays.size
                text = delays[pos].first
                p.edit().putInt("delay", delays[pos].second).apply()
            }
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            listOf(link, host, user, pass, delay).forEach { addView(it) }
        }
        AlertDialog.Builder(a).setTitle("Lista IPTV")
            .setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Testar e salvar") { _, _ ->
                fun v(e: EditText) = e.text.toString().trim()
                fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
                val url = v(link).ifEmpty {
                    "${v(host).trimEnd('/')}/get.php?username=${enc(v(user))}&password=${enc(v(pass))}&type=m3u_plus&output=m3u8"
                }
                Toast.makeText(a, "Carregando a lista…", Toast.LENGTH_SHORT).show()
                thread {
                    val n = runCatching { download(url) }.getOrDefault(0)
                    // Só troca a lista salva se a nova carregar
                    if (n > 0) p.edit().putString("url", url).putString("link", v(link))
                        .putString("host", v(host)).putString("user", v(user)).putString("pass", v(pass)).apply()
                    a.runOnUiThread {
                        val msg = if (n > 0) "$n canais salvos" else "Não foi possível carregar a lista"
                        Toast.makeText(a, msg, Toast.LENGTH_LONG).show()
                        if (n > 0) onDone()
                    }
                }
            }.show()
    }

    fun play(c: Context, list: List<IptvChannel>) {
        c.startActivity(
            Intent(c, PlayerActivity::class.java)
                .putExtra("urls", list.map { it.url }.toTypedArray())
                .putExtra("delay", prefs(c).getInt("delay", 25))
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private var errors = 0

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
        fun open(i: Int) {
            p.setMediaItem(
                PlayerItem.Builder().setUri(urls[i % urls.size])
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
                if (++errors <= 5) open(errors)
                else Toast.makeText(this@PlayerActivity, "Canal indisponível", Toast.LENGTH_LONG).show()
            }
        })
        setContentView(PlayerView(this).apply { player = p; useController = false; keepScreenOn = true })
        player = p
        errors = 0
        open(0)
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
