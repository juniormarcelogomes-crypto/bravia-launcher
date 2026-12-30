package com.joao.bravialauncher

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import java.text.Normalizer

sealed class VoiceRouteResult {
    data class Opened(val appName: String, val query: String) : VoiceRouteResult()
    data class NotInstalled(val appName: String, val packageName: String) : VoiceRouteResult()
    data object EmptyQuery : VoiceRouteResult()
}

object VoiceCommandRouter {

    const val UNITV_PACKAGE = "com.integration.unitvsiptv"
    const val GLOBOPLAY_PACKAGE = "com.globo.globotv"
    const val TIZENTUBE_PACKAGE = "io.gh.reisxd.tizentube.cobalt"
    const val TIZENTUBE_ACTIVITY = "dev.cobalt.app.MainActivity"

    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return decomposed.lowercase().trim()
    }

    fun route(context: Context, rawSpokenText: String, smartTube: Boolean = false): VoiceRouteResult {
        val cleanQuery = rawSpokenText.trim()
        if (cleanQuery.isEmpty()) return VoiceRouteResult.EmptyQuery

        val normalized = normalize(cleanQuery)

        return when {
            normalized.contains("filme") -> {
                openExactPackage(context, UNITV_PACKAGE, "UniTV Free", cleanQuery)
            }
            normalized.contains("novela") -> {
                openExactPackage(context, GLOBOPLAY_PACKAGE, "Globoplay", cleanQuery)
            }
            smartTube -> {
                openSmartTubeOrTizenTubeSearch(context, cleanQuery)
            }
            else -> {
                openTizenTubeSearch(context, cleanQuery)
            }
        }
    }

    private fun openSmartTubeOrTizenTubeSearch(context: Context, query: String): VoiceRouteResult {
        val searchUrl = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        for (pkg in ExternalApps.SMARTTUBE_PACKAGES) {
            val mediaSearchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(pkg)
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartIfResolvable(context, mediaSearchIntent)) {
                return VoiceRouteResult.Opened("SmartTube", query)
            }
            val viewSearchIntent = Intent(Intent.ACTION_VIEW, searchUrl).apply {
                setPackage(pkg)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartIfResolvable(context, viewSearchIntent)) {
                return VoiceRouteResult.Opened("SmartTube", query)
            }
            val direct = openExactPackage(context, pkg, "SmartTube", query)
            if (direct is VoiceRouteResult.Opened) return direct
        }
        return openTizenTubeSearch(context, query)
    }

    private fun openExactPackage(
        context: Context,
        packageName: String,
        displayName: String,
        query: String
    ): VoiceRouteResult {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)

        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                context.startActivity(intent)
                VoiceRouteResult.Opened(displayName, query)
            } catch (_: Exception) {
                VoiceRouteResult.NotInstalled(displayName, packageName)
            }
        }
        return VoiceRouteResult.NotInstalled(displayName, packageName)
    }

    private fun openTizenTubeSearch(context: Context, query: String): VoiceRouteResult {
        val pm = context.packageManager

        // 1) Tenta MEDIA_PLAY_FROM_SEARCH com SearchManager.QUERY diretamente no TizenTube.
        val mediaSearchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage(TIZENTUBE_PACKAGE)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartIfResolvable(context, mediaSearchIntent)) {
            return VoiceRouteResult.Opened("TizenTube", query)
        }

        // 2) Fallback: ACTION_VIEW com URL de pesquisa do YouTube no TizenTube.
        val viewSearchIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        ).apply {
            setPackage(TIZENTUBE_PACKAGE)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartIfResolvable(context, viewSearchIntent)) {
            return VoiceRouteResult.Opened("TizenTube", query)
        }

        // 3) Último fallback: abre a MainActivity confirmada do TizenTube (se instalada).
        val directActivityIntent = Intent().apply {
            component = ComponentName(TIZENTUBE_PACKAGE, TIZENTUBE_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (directActivityIntent.resolveActivity(pm) != null) {
            return try {
                context.startActivity(directActivityIntent)
                VoiceRouteResult.Opened("TizenTube", query)
            } catch (_: Exception) {
                VoiceRouteResult.NotInstalled("TizenTube", TIZENTUBE_PACKAGE)
            }
        }

        return openExactPackage(context, TIZENTUBE_PACKAGE, "TizenTube", query)
    }

    private fun tryStartIfResolvable(context: Context, intent: Intent): Boolean {
        if (intent.resolveActivity(context.packageManager) == null) return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
