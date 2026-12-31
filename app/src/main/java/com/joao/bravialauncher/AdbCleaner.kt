package com.joao.bravialauncher

import android.content.Context
import android.provider.Settings
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Força a parada dos apps pelo ADB de rede da própria TV (porta 5555). */
object AdbCleaner {

    private val packageName = Regex("[A-Za-z0-9_.]+")
    private val protectedPrefixes = listOf(
        "android", "com.android.", "com.google.android.gms", "com.google.android.gsf",
        "com.google.android.katniss", "com.google.android.inputmethod", "com.google.android.tv",
        "com.google.android.apps.tv.launcherx", "com.sony.dtv", "com.mediatek"
    )

    fun forceStop(context: Context, launchable: List<String>): Boolean {
        val executor = Executors.newSingleThreadExecutor()
        var dadb: Dadb? = null
        return try {
            val privateKey = File(context.filesDir, "adbkey")
            val publicKey = File(context.filesDir, "adbkey.pub")
            if (!privateKey.exists() || !publicKey.exists()) AdbKeyPair.generate(privateKey, publicKey)
            val connection = Dadb.create("127.0.0.1", 5555, AdbKeyPair.read(privateKey, publicKey))
            dadb = connection
            // 40 s: tempo para aceitar a autorização na tela da TV
            executor.submit<Boolean> {
                val installed = connection.shell("pm list packages -3").allOutput
                    .lineSequence().map { it.removePrefix("package:").trim() }.toList()
                // Preserva o launcher, o teclado e os serviços de acessibilidade ativos
                val keep = listOf(
                    Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).flatMap { Settings.Secure.getString(context.contentResolver, it).orEmpty().split(":") }
                    .map { it.substringBefore("/") }.toSet() + context.packageName
                val targets = (installed + launchable).distinct().filter { pkg ->
                    pkg.matches(packageName) && pkg !in keep &&
                        protectedPrefixes.none { pkg == it || (it != "android" && pkg.startsWith(it)) }
                }
                targets.isEmpty() ||
                    connection.shell(targets.joinToString("; ") { "am force-stop $it" }).exitCode == 0
            }.get(40, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        } finally {
            try { dadb?.close() } catch (_: Exception) {}
            executor.shutdownNow()
        }
    }
}
