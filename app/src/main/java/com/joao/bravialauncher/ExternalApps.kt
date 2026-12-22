package com.joao.bravialauncher

import android.content.Context
import android.content.Intent
import android.net.Uri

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

    /** Live do jogo; sem ela, a página de lives do canal. TizenTube primeiro, depois o padrão. */
    fun openYouTube(context: Context, match: FootballMatch): Boolean {
        val url = listOfNotNull(match.youtubeLiveUrl, match.youtubeChannelUrl)
            .firstOrNull { isYouTubeUrl(it) } ?: return false
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        return tryStart(context, Intent(view).setPackage(VoiceCommandRouter.TIZENTUBE_PACKAGE)) ||
            tryStart(context, view)
    }

    // O jogos.json é remoto: só aceita links https do próprio YouTube.
    private fun isYouTubeUrl(url: String): Boolean {
        val uri = Uri.parse(url)
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" &&
            (host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com"))
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        // ActivityNotFoundException ou SecurityException
        false
    }
}
