package com.joao.bravialauncher

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Abertura de conteúdo em apps externos (Stremio e YouTube/TizenTube). */
object ExternalApps {

    const val STREMIO_PACKAGE = "com.stremio.one"

    enum class Result { OPENED, APP_ONLY, FAILED }

    fun openStremio(context: Context, type: String, imdbId: String): Result {
        if (TmdbClient.isValidImdbId(imdbId)) {
            val uri = Uri.parse("stremio:///detail/$type/$imdbId")
            if (tryStart(context, Intent(Intent.ACTION_VIEW, uri))) return Result.OPENED
        }
        val pm = context.packageManager
        val app = pm.getLeanbackLaunchIntentForPackage(STREMIO_PACKAGE)
            ?: pm.getLaunchIntentForPackage(STREMIO_PACKAGE)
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
