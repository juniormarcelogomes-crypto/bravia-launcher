package com.joao.bravialauncher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/** Abertura de conteúdo em apps externos (Nuvio e YouTube/TizenTube). */
object ExternalApps {

    private val NUVIO_PACKAGES = listOf("com.nuvio.tv", "com.nuvio.app")

    enum class Result { OPENED, APP_ONLY, FAILED }

    /** Abre a página do título no Nuvio TV, sem iniciar a reprodução. */
    fun openNuvio(context: Context, type: String, imdbId: String): Result {
        if (TmdbClient.isValidImdbId(imdbId)) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse("nuvio://detail/$type/$imdbId"))
            if (NUVIO_PACKAGES.any { tryStart(context, Intent(view).setPackage(it)) }) return Result.OPENED
        }
        val pm = context.packageManager
        val app = NUVIO_PACKAGES.firstNotNullOfOrNull {
            pm.getLeanbackLaunchIntentForPackage(it) ?: pm.getLaunchIntentForPackage(it)
        }
        return if (app != null && tryStart(context, app)) Result.APP_ONLY else Result.FAILED
    }

    internal val SMARTTUBE_PACKAGES = listOf(
        "org.smarttube.stable", "org.smarttube.beta",
        "com.liskovsoft.smarttubetv.beta", "com.teamsmart.videomanager.tv"
    )

    private const val STREMIO_PACKAGE = "com.stremio.one"

    /** Abre a página do título no Stremio, sem iniciar a reprodução. */
    fun openStremio(context: Context, type: String, imdbId: String): Result {
        if (TmdbClient.isValidImdbId(imdbId)) {
            val path = if (type == "movie") "movie/$imdbId/$imdbId" else "series/$imdbId"
            val view = Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///detail/$path"))
            if (tryStart(context, view.setPackage(STREMIO_PACKAGE))) return Result.OPENED
        }
        val pm = context.packageManager
        val app = pm.getLeanbackLaunchIntentForPackage(STREMIO_PACKAGE)
            ?: pm.getLaunchIntentForPackage(STREMIO_PACKAGE)
        return if (app != null && tryStart(context, app)) Result.APP_ONLY else Result.FAILED
    }

    /** Abre no app escolhido; se não der, no padrão da TV (APP_ONLY). */
    fun openVideo(context: Context, url: String, smartTube: Boolean): Result {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val packages = if (smartTube) SMARTTUBE_PACKAGES else listOf(VoiceCommandRouter.TIZENTUBE_PACKAGE)
        if (packages.any { tryStart(context, Intent(view).setPackage(it)) }) return Result.OPENED
        return if (tryStart(context, view)) Result.APP_ONLY else Result.FAILED
    }

    /** Live do jogo; sem ela, a página de lives do canal. */
    fun openYouTube(context: Context, match: FootballMatch, smartTube: Boolean): Result {
        val url = listOfNotNull(match.youtubeLiveUrl, match.youtubeChannelUrl)
            .firstOrNull { isYouTubeUrl(it) } ?: return Result.FAILED
        return openVideo(context, url, smartTube)
    }

    // O jogos.json é remoto: só aceita links https do próprio YouTube.
    private fun isYouTubeUrl(url: String): Boolean {
        val uri = Uri.parse(url)
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme?.equals("https", ignoreCase = true) == true &&
            (host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com"))
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        // ActivityNotFoundException ou SecurityException
        Log.w("ExternalApps", "Falha ao abrir ${intent.action} (${intent.`package`}): ${e.javaClass.simpleName}: ${e.message}")
        false
    }
}
