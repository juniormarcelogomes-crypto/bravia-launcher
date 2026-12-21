package com.joao.bravialauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.Normalizer

data class LeagueInfo(
    val displayName: String,
    val country: String,
    val logoUrl: String,
    val accentHex: String,
    val badgeText: String
)

object BrandLogos {

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase()
            .trim()

    fun resolveLeague(rawLeague: String, flag: String): LeagueInfo {
        val n = norm(rawLeague)
        return when {
            "laliga" in n || "la liga" in n -> LeagueInfo(
                displayName = "LaLiga",
                country = "Espanha",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/15.png",
                accentHex = "#FF4B44",
                badgeText = "LL"
            )
            "premier league" in n -> LeagueInfo(
                displayName = "Premier League",
                country = "Inglaterra",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/23.png",
                accentHex = "#A855F7",
                badgeText = "PL"
            )
            "serie b" in n && ("brasil" in n || "bra" in n || flag.contains("🇧🇷")) -> LeagueInfo(
                displayName = "Brasileirão B",
                country = "Brasil",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/86.png",
                accentHex = "#22C55E",
                badgeText = "B"
            )
            "brasileir" in n || ("serie a" in n && ("brasil" in n || flag.contains("🇧🇷"))) -> LeagueInfo(
                displayName = "Brasileirão",
                country = "Brasil",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/85.png",
                accentHex = "#22C55E",
                badgeText = "BR"
            )
            "copa do brasil" in n -> LeagueInfo(
                displayName = "Copa do Brasil",
                country = "Brasil",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/84.png",
                accentHex = "#10B981",
                badgeText = "CB"
            )
            "libertadores" in n -> LeagueInfo(
                displayName = "Libertadores",
                country = "América do Sul",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/13.png",
                accentHex = "#F59E0B",
                badgeText = "LIB"
            )
            "sul-americana" in n || "sul americana" in n || "sudamericana" in n -> LeagueInfo(
                displayName = "Sul-Americana",
                country = "América do Sul",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/74.png",
                accentHex = "#38BDF8",
                badgeText = "SUL"
            )
            "champions" in n -> LeagueInfo(
                displayName = "Champions League",
                country = "Europa",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/2.png",
                accentHex = "#60A5FA",
                badgeText = "UCL"
            )
            "europa league" in n -> LeagueInfo(
                displayName = "Europa League",
                country = "Europa",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/2310.png",
                accentHex = "#F97316",
                badgeText = "UEL"
            )
            "conference" in n -> LeagueInfo(
                displayName = "Conference League",
                country = "Europa",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/20296.png",
                accentHex = "#22C55E",
                badgeText = "UECL"
            )
            "serie a" in n -> LeagueInfo(
                displayName = "Serie A",
                country = "Itália",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/12.png",
                accentHex = "#38BDF8",
                badgeText = "SA"
            )
            "bundesliga" in n -> LeagueInfo(
                displayName = "Bundesliga",
                country = "Alemanha",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/10.png",
                accentHex = "#EF4444",
                badgeText = "BL"
            )
            "ligue 1" in n -> LeagueInfo(
                displayName = "Ligue 1",
                country = "França",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/9.png",
                accentHex = "#3B82F6",
                badgeText = "L1"
            )
            "fa cup" in n -> LeagueInfo(
                displayName = "FA Cup",
                country = "Inglaterra",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/40.png",
                accentHex = "#EF4444",
                badgeText = "FA"
            )
            "copa del rey" in n -> LeagueInfo(
                displayName = "Copa del Rey",
                country = "Espanha",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/80.png",
                accentHex = "#F59E0B",
                badgeText = "CR"
            )
            "portugal" in n || "primeira liga" in n -> LeagueInfo(
                displayName = "Liga Portugal",
                country = "Portugal",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/14.png",
                accentHex = "#10B981",
                badgeText = "LP"
            )
            "argentina" in n || "profesional" in n -> LeagueInfo(
                displayName = "Liga Profesional",
                country = "Argentina",
                logoUrl = "https://a.espncdn.com/i/leaguelogos/soccer/500/1.png",
                accentHex = "#38BDF8",
                badgeText = "AR"
            )
            "carioca" in n -> LeagueInfo(
                displayName = "Carioca",
                country = "Rio de Janeiro",
                logoUrl = "",
                accentHex = "#38BDF8",
                badgeText = "RJ"
            )
            "paulista" in n -> LeagueInfo(
                displayName = "Paulista",
                country = "São Paulo",
                logoUrl = "",
                accentHex = "#F59E0B",
                badgeText = "SP"
            )
            else -> LeagueInfo(
                displayName = rawLeague.ifBlank { "Futebol" },
                country = "",
                logoUrl = "",
                accentHex = "#5EEAD4",
                badgeText = rawLeague.take(2).uppercase().ifBlank { "FC" }
            )
        }
    }

    fun makeLeagueFallbackDrawable(context: Context, info: LeagueInfo, sizeDp: Int = 22): Drawable {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt().coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(info.accentHex)
            alpha = 46
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(info.accentHex)
            style = Paint.Style.STROKE
            strokeWidth = (1.2f * d).coerceAtLeast(1.2f)
        }
        val rect = RectF(1.5f, 1.5f, size - 1.5f, size - 1.5f)
        val r = size * 0.28f
        c.drawRoundRect(rect, r, r, bg)
        c.drawRoundRect(rect, r, r, stroke)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * if (info.badgeText.length >= 3) 0.30f else 0.38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val y = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        c.drawText(info.badgeText.take(3), size / 2f, y, textPaint)
        return BitmapDrawable(context.resources, bmp)
    }

    fun makeShieldPlaceholder(context: Context, sizeDp: Int = 30): Bitmap {
        val d = context.resources.displayMetrics.density
        val s = (sizeDp * d).toInt().coerceAtLeast(18)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val path = Path().apply {
            moveTo(s * 0.50f, s * 0.08f)
            lineTo(s * 0.86f, s * 0.22f)
            lineTo(s * 0.82f, s * 0.60f)
            quadTo(s * 0.72f, s * 0.82f, s * 0.50f, s * 0.93f)
            quadTo(s * 0.28f, s * 0.82f, s * 0.18f, s * 0.60f)
            lineTo(s * 0.14f, s * 0.22f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#263440") }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#55FFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = (1.2f * d).coerceAtLeast(1.2f)
        }
        c.drawPath(path, fill)
        c.drawPath(path, stroke)
        return bmp
    }

    /**
     * Cria um selo de emissora com visual fiel à identidade oficial da marca
     * (CazéTV, ESPN, Disney+, Premiere, SporTV, Globo, Prime Video, Max, etc.).
     */
    fun createChannelLogoView(context: Context, rawChannel: String, compact: Boolean = false): View {
        val d = context.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * d).toInt()
        val lower = norm(rawChannel)

        val hDp = if (compact) 16f else 20f
        val textSp = if (compact) 8.2f else 9.2f

        val (bgStart, bgEnd, borderHex, fgHex, label, italic, iconKind) = when {
            "caze" in lower -> ChannelStyle("#FACC15", "#EAB308", "#FEF08A", "#0A0A0A", "CAZÉTV", true, "play_dark")
            "espn 4" in lower -> ChannelStyle("#B91C1C", "#DC2626", "#FCA5A5", "#FFFFFF", "ESPN 4", true, "none")
            "espn 3" in lower -> ChannelStyle("#B91C1C", "#DC2626", "#FCA5A5", "#FFFFFF", "ESPN 3", true, "none")
            "espn 2" in lower -> ChannelStyle("#B91C1C", "#DC2626", "#FCA5A5", "#FFFFFF", "ESPN 2", true, "none")
            "espn" in lower -> ChannelStyle("#B91C1C", "#DC2626", "#FCA5A5", "#FFFFFF", "ESPN", true, "none")
            "disney" in lower -> ChannelStyle("#0B2A6B", "#14539A", "#38BDF8", "#FFFFFF", "Disney+", false, "arc")
            "premiere" in lower -> ChannelStyle("#0B4F2B", "#15803D", "#4ADE80", "#FFFFFF", "PREMIERE", true, "dot_green")
            "sportv" in lower -> ChannelStyle("#0A3264", "#0284C7", "#7DD3FC", "#FFFFFF", "sportv", false, "dot_cyan")
            "globo" in lower -> ChannelStyle("#172554", "#0D9488", "#99F6E4", "#FFFFFF", "globo", false, "globo")
            "prime" in lower -> ChannelStyle("#003A5C", "#0073A8", "#38BDF8", "#FFFFFF", "prime", false, "smile")
            "paramount" in lower -> ChannelStyle("#0043B3", "#0064FF", "#93C5FD", "#FFFFFF", "Paramount+", false, "none")
            "youtube" in lower -> ChannelStyle("#991B1B", "#DC2626", "#FCA5A5", "#FFFFFF", "YouTube", false, "play_light")
            "tnt" in lower -> ChannelStyle("#0F172A", "#1E293B", "#F8FAFC", "#FFFFFF", "TNT", false, "none")
            "max" in lower || "hbo" in lower -> ChannelStyle("#0F172A", "#312E81", "#A5B4FC", "#FFFFFF", "max", false, "none")
            "sbt" in lower -> ChannelStyle("#0F172A", "#1D4ED8", "#93C5FD", "#FFFFFF", "SBT", false, "none")
            "band" in lower -> ChannelStyle("#14532D", "#15803D", "#86EFAC", "#FFFFFF", "BAND", true, "none")
            "record" in lower -> ChannelStyle("#1E3A8A", "#2563EB", "#93C5FD", "#FFFFFF", "RECORD", false, "none")
            "goat" in lower -> ChannelStyle("#18181B", "#27272A", "#FACC15", "#FACC15", "GOAT", true, "none")
            "dazn" in lower -> ChannelStyle("#09090B", "#18181B", "#FFFFFF", "#FFFFFF", "DAZN", false, "none")
            "apple" in lower -> ChannelStyle("#09090B", "#27272A", "#D4D4D8", "#FFFFFF", "Apple TV+", false, "none")
            "claro" in lower -> ChannelStyle("#991B1B", "#DC2626", "#FCA5A5", "#FFFFFF", "Claro tv+", false, "none")
            "star" in lower -> ChannelStyle("#4C1D95", "#EA580C", "#FDBA74", "#FFFFFF", "STAR+", false, "none")
            "nosso" in lower -> ChannelStyle("#065F46", "#0D9488", "#5EEAD4", "#FFFFFF", "NOSSO FUT", false, "none")
            "a confirmar" in lower -> ChannelStyle("#1E293B", "#1E293B", "#475569", "#CBD5E1", "A confirmar", false, "none")
            else -> ChannelStyle("#122B32", "#1B3B44", "#55FFFFFF", "#E2E8F0", rawChannel.take(12), false, "none")
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(if (compact) 5.5f else 7f), 0, dp(if (compact) 6f else 7.5f), 0)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor(bgStart), Color.parseColor(bgEnd))
            ).apply {
                cornerRadius = dp(5f).toFloat()
                setStroke(dp(0.8f).coerceAtLeast(1), Color.parseColor(borderHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(hDp)
            ).apply {
                marginEnd = dp(4f)
            }
        }

        if (iconKind != "none") {
            val markSize = dp(if (compact) 9f else 11f)
            val mark = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(markSize, markSize).apply {
                    marginEnd = dp(3f)
                }
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(makeChannelMark(context, iconKind, markSize))
            }
            pill.addView(mark)
        }

        val tv = TextView(context).apply {
            text = label
            textSize = textSp
            setTextColor(Color.parseColor(fgHex))
            typeface = Typeface.create(
                Typeface.SANS_SERIF,
                if (italic) Typeface.BOLD_ITALIC else Typeface.BOLD
            )
            maxLines = 1
            includeFontPadding = false
            letterSpacing = if (label == "ESPN" || label == "PREMIERE" || label == "CAZÉTV") 0.04f else 0f
        }
        pill.addView(tv)
        return pill
    }

    private data class ChannelStyle(
        val bgStart: String,
        val bgEnd: String,
        val borderHex: String,
        val fgHex: String,
        val label: String,
        val italic: Boolean,
        val iconKind: String
    )

    private fun makeChannelMark(context: Context, kind: String, sizePx: Int): Drawable {
        val s = sizePx.coerceAtLeast(10)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind) {
            "play_dark", "play_light" -> {
                p.color = if (kind == "play_dark") Color.parseColor("#0A0A0A") else Color.WHITE
                val path = Path().apply {
                    moveTo(s * 0.22f, s * 0.14f)
                    lineTo(s * 0.88f, s * 0.50f)
                    lineTo(s * 0.22f, s * 0.86f)
                    close()
                }
                c.drawPath(path, p)
            }
            "dot_green" -> {
                p.color = Color.parseColor("#4ADE80")
                c.drawCircle(s * 0.5f, s * 0.5f, s * 0.36f, p)
            }
            "dot_cyan" -> {
                p.color = Color.parseColor("#38BDF8")
                c.drawCircle(s * 0.5f, s * 0.5f, s * 0.34f, p)
            }
            "globo" -> {
                p.shader = LinearGradient(
                    0f, 0f, s.toFloat(), s.toFloat(),
                    intArrayOf(
                        Color.parseColor("#38BDF8"),
                        Color.parseColor("#22C55E"),
                        Color.parseColor("#FACC15"),
                        Color.parseColor("#EF4444")
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                c.drawCircle(s * 0.5f, s * 0.5f, s * 0.44f, p)
                p.shader = null
                p.color = Color.WHITE
                c.drawRoundRect(RectF(s * 0.26f, s * 0.30f, s * 0.74f, s * 0.70f), s * 0.1f, s * 0.1f, p)
                p.color = Color.parseColor("#0D9488")
                c.drawCircle(s * 0.5f, s * 0.5f, s * 0.14f, p)
            }
            "arc" -> {
                p.color = Color.parseColor("#7DD3FC")
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.14f
                p.strokeCap = Paint.Cap.ROUND
                c.drawArc(RectF(s * 0.08f, s * 0.28f, s * 0.92f, s * 1.1f), 205f, 130f, false, p)
            }
            "smile" -> {
                p.color = Color.parseColor("#38BDF8")
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.15f
                p.strokeCap = Paint.Cap.ROUND
                c.drawArc(RectF(s * 0.12f, s * 0.18f, s * 0.88f, s * 0.84f), 20f, 140f, false, p)
            }
        }
        return BitmapDrawable(context.resources, bmp)
    }

    /**
     * Ícones monocromáticos limpos no padrão Android TV (utilidades, abas, ações e HDMI).
     */
    fun makeIcon(context: Context, kind: String, sizeDp: Int = 20, colorHex: String = "#FFFFFF"): Drawable {
        val d = context.resources.displayMetrics.density
        val s = (sizeDp * d).toInt().coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val col = Color.parseColor(colorHex)
        val sw = (1.7f * d).coerceAtLeast(1.8f)

        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            style = Paint.Style.STROKE
            strokeWidth = sw
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            style = Paint.Style.FILL
        }

        val cx = s / 2f
        val cy = s / 2f
        val r = s * 0.36f

        when (kind) {
            "compass" -> {
                c.drawCircle(cx, cy, s*0.43f, stroke)
                android.graphics.Path().let { p -> p.moveTo(s*0.68f, s*0.32f); p.lineTo(s*0.57f, s*0.57f); p.lineTo(s*0.32f, s*0.68f); p.lineTo(s*0.43f, s*0.43f); p.lineTo(s*0.68f, s*0.32f); c.drawPath(p, stroke) }
            }
            "trending" -> {
                android.graphics.Path().let { p -> p.moveTo(s*0.1f, s*0.12f); p.lineTo(s*0.1f, s*0.86f); p.lineTo(s*0.92f, s*0.86f); c.drawPath(p, stroke) }
                android.graphics.Path().let { p -> p.moveTo(s*0.22f, s*0.66f); p.lineTo(s*0.42f, s*0.42f); p.lineTo(s*0.56f, s*0.56f); p.lineTo(s*0.86f, s*0.22f); c.drawPath(p, stroke) }
                android.graphics.Path().let { p -> p.moveTo(s*0.66f, s*0.22f); p.lineTo(s*0.86f, s*0.22f); p.lineTo(s*0.86f, s*0.42f); c.drawPath(p, stroke) }
            }
            "football" -> {
                c.drawCircle(cx, cy, s*0.43f, stroke)
                android.graphics.Path().let { p -> p.moveTo(s*0.5f, s*0.32f); p.lineTo(s*0.67f, s*0.45f); p.lineTo(s*0.61f, s*0.65f); p.lineTo(s*0.39f, s*0.65f); p.lineTo(s*0.33f, s*0.45f); p.lineTo(s*0.5f, s*0.32f); c.drawPath(p, stroke) }
                c.drawLine(s*0.5f, s*0.32f, s*0.5f, s*0.07f, stroke)
                c.drawLine(s*0.67f, s*0.45f, s*0.91f, s*0.37f, stroke)
                c.drawLine(s*0.61f, s*0.65f, s*0.76f, s*0.85f, stroke)
                c.drawLine(s*0.39f, s*0.65f, s*0.24f, s*0.85f, stroke)
                c.drawLine(s*0.33f, s*0.45f, s*0.09f, s*0.37f, stroke)
            }
            "recents" -> {
                c.drawRoundRect(s*0.32f, s*0.32f, s*0.88f, s*0.88f, s*0.08f, s*0.08f, stroke)
                android.graphics.Path().let { p -> p.moveTo(s*0.18f, s*0.66f); p.lineTo(s*0.12f, s*0.66f); p.lineTo(s*0.12f, s*0.12f); p.lineTo(s*0.66f, s*0.12f); p.lineTo(s*0.66f, s*0.18f); c.drawPath(p, stroke) }
            }
            "cache" -> {
                c.drawLine(s*0.9f, s*0.1f, s*0.56f, s*0.44f, stroke)
                android.graphics.Path().let { p -> p.moveTo(s*0.44f, s*0.36f); p.lineTo(s*0.66f, s*0.58f); p.lineTo(s*0.46f, s*0.9f); p.lineTo(s*0.1f, s*0.56f); p.lineTo(s*0.44f, s*0.36f); c.drawPath(p, stroke) }
                c.drawLine(s*0.26f, s*0.72f, s*0.38f, s*0.6f, stroke)
                c.drawLine(s*0.36f, s*0.82f, s*0.47f, s*0.69f, stroke)
            }
            "bookmark_clock" -> {
                c.drawArc(s*0.08f, s*0.08f, s*0.84f, s*0.84f, 60f, 300f, false, stroke)
                c.drawLine(s*0.46f, s*0.24f, s*0.46f, s*0.46f, stroke)
                c.drawLine(s*0.46f, s*0.46f, s*0.6f, s*0.54f, stroke)
                android.graphics.Path().let { p -> p.moveTo(s*0.6f, s*0.6f); p.lineTo(s*0.92f, s*0.6f); p.lineTo(s*0.92f, s*0.95f); p.lineTo(s*0.76f, s*0.83f); p.lineTo(s*0.6f, s*0.95f); p.lineTo(s*0.6f, s*0.6f); c.drawPath(p, fill) }
            }
            "football" -> {
                // Bola de futebol monocromática limpa
                c.drawCircle(cx, cy, r, stroke)
                val pent = Path()
                val pr = r * 0.38f
                for (i in 0 until 5) {
                    val a = Math.toRadians((i * 72 - 90).toDouble())
                    val px = cx + (Math.cos(a) * pr).toFloat()
                    val py = cy + (Math.sin(a) * pr).toFloat()
                    if (i == 0) pent.moveTo(px, py) else pent.lineTo(px, py)
                    val ox = cx + (Math.cos(a) * r).toFloat()
                    val oy = cy + (Math.sin(a) * r).toFloat()
                    c.drawLine(px, py, ox, oy, stroke.apply { strokeWidth = sw * 0.85f })
                }
                pent.close()
                c.drawPath(pent, fill)
                stroke.strokeWidth = sw
            }
            "mic" -> {
                val cap = RectF(cx - s * 0.14f, s * 0.14f, cx + s * 0.14f, s * 0.56f)
                c.drawRoundRect(cap, s * 0.14f, s * 0.14f, stroke)
                c.drawArc(RectF(cx - s * 0.26f, s * 0.30f, cx + s * 0.26f, s * 0.72f), 0f, 180f, false, stroke)
                c.drawLine(cx, s * 0.72f, cx, s * 0.86f, stroke)
                c.drawLine(cx - s * 0.15f, s * 0.86f, cx + s * 0.15f, s * 0.86f, stroke)
            }
            "recents" -> {
                // Ícone de multitarefas (cartões sobrepostos estilo Google TV)
                val back = RectF(s * 0.26f, s * 0.18f, s * 0.84f, s * 0.64f)
                c.drawRoundRect(back, s * 0.08f, s * 0.08f, stroke)
                val front = RectF(s * 0.16f, s * 0.34f, s * 0.72f, s * 0.80f)
                val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.TRANSPARENT }
                c.drawRoundRect(front, s * 0.08f, s * 0.08f, clear)
                c.drawRoundRect(front, s * 0.08f, s * 0.08f, stroke)
            }
            "cache" -> {
                // Ícone de limpar cache (lixeira/borracha limpa + faísca)
                c.drawLine(s * 0.22f, s * 0.30f, s * 0.78f, s * 0.30f, stroke)
                c.drawLine(s * 0.40f, s * 0.20f, s * 0.60f, s * 0.20f, stroke)
                val body = Path().apply {
                    moveTo(s * 0.28f, s * 0.30f)
                    lineTo(s * 0.33f, s * 0.82f)
                    lineTo(s * 0.67f, s * 0.82f)
                    lineTo(s * 0.72f, s * 0.30f)
                }
                c.drawPath(body, stroke)
                c.drawLine(s * 0.44f, s * 0.44f, s * 0.44f, s * 0.69f, stroke)
                c.drawLine(s * 0.56f, s * 0.44f, s * 0.56f, s * 0.69f, stroke)
            }
            "wifi" -> {
                val baseY = s * 0.76f
                c.drawArc(RectF(cx - s * 0.38f, baseY - s * 0.52f, cx + s * 0.38f, baseY + s * 0.24f), 220f, 100f, false, stroke)
                c.drawArc(RectF(cx - s * 0.25f, baseY - s * 0.34f, cx + s * 0.25f, baseY + s * 0.16f), 220f, 100f, false, stroke)
                c.drawCircle(cx, baseY - s * 0.02f, s * 0.06f, fill)
            }
            "hdmi" -> {
                val body = Path().apply {
                    moveTo(s * 0.16f, s * 0.30f)
                    lineTo(s * 0.84f, s * 0.30f)
                    lineTo(s * 0.84f, s * 0.58f)
                    lineTo(s * 0.72f, s * 0.72f)
                    lineTo(s * 0.28f, s * 0.72f)
                    lineTo(s * 0.16f, s * 0.58f)
                    close()
                }
                c.drawPath(body, stroke)
                c.drawLine(s * 0.30f, s * 0.48f, s * 0.70f, s * 0.48f, stroke)
            }
            "config" -> {
                // Engrenagem limpa no padrão Android TV
                val innerR = s * 0.14f
                val midR = s * 0.27f
                val outerR = s * 0.38f
                c.drawCircle(cx, cy, innerR, stroke)
                c.drawCircle(cx, cy, midR, stroke)
                for (i in 0 until 8) {
                    val a = Math.toRadians((i * 45).toDouble())
                    val x1 = cx + (Math.cos(a) * midR).toFloat()
                    val y1 = cy + (Math.sin(a) * midR).toFloat()
                    val x2 = cx + (Math.cos(a) * outerR).toFloat()
                    val y2 = cy + (Math.sin(a) * outerR).toFloat()
                    c.drawLine(x1, y1, x2, y2, stroke)
                }
            }
            "bookmark_clock" -> {
                // Ícone de relógio/marcador para "ASSISTIR DEPOIS"
                c.drawCircle(cx, cy, r, stroke)
                c.drawLine(cx, cy, cx, cy - r * 0.52f, stroke)
                c.drawLine(cx, cy, cx + r * 0.46f, cy + r * 0.18f, stroke)
            }
            "play" -> {
                val path = Path().apply {
                    moveTo(s * 0.26f, s * 0.18f)
                    lineTo(s * 0.82f, s * 0.50f)
                    lineTo(s * 0.26f, s * 0.82f)
                    close()
                }
                c.drawPath(path, fill)
            }
            "plus_circle" -> {
                c.drawCircle(cx, cy, r, stroke)
                c.drawLine(cx - r * 0.48f, cy, cx + r * 0.48f, cy, stroke)
                c.drawLine(cx, cy - r * 0.48f, cx, cy + r * 0.48f, stroke)
            }
            "check_circle" -> {
                c.drawCircle(cx, cy, r, stroke)
                val path = Path().apply {
                    moveTo(cx - r * 0.42f, cy + r * 0.02f)
                    lineTo(cx - r * 0.10f, cy + r * 0.34f)
                    lineTo(cx + r * 0.46f, cy - r * 0.30f)
                }
                c.drawPath(path, stroke)
            }
            "power" -> {
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -50f, 280f, false, stroke)
                c.drawLine(cx, cy - r * 1.1f, cx, cy - r * 0.15f, stroke)
            }
            "tv_box" -> {
                c.drawRoundRect(RectF(s * 0.14f, s * 0.24f, s * 0.86f, s * 0.66f), s * 0.08f, s * 0.08f, stroke)
                c.drawLine(s * 0.34f, s * 0.78f, s * 0.66f, s * 0.78f, stroke)
                c.drawLine(cx, s * 0.66f, cx, s * 0.78f, stroke)
            }
            "ps5" -> {
                // Controle / gamepad moderno
                c.drawRoundRect(RectF(s * 0.14f, s * 0.30f, s * 0.86f, s * 0.72f), s * 0.20f, s * 0.20f, stroke)
                c.drawLine(s * 0.28f, s * 0.51f, s * 0.44f, s * 0.51f, stroke)
                c.drawLine(s * 0.36f, s * 0.43f, s * 0.36f, s * 0.59f, stroke)
                c.drawCircle(s * 0.66f, s * 0.46f, s * 0.045f, fill)
                c.drawCircle(s * 0.73f, s * 0.56f, s * 0.045f, fill)
            }
            "soundbar" -> {
                c.drawRoundRect(RectF(s * 0.10f, s * 0.38f, s * 0.90f, s * 0.64f), s * 0.12f, s * 0.12f, stroke)
                c.drawCircle(s * 0.26f, s * 0.51f, s * 0.055f, fill)
                c.drawCircle(s * 0.50f, s * 0.51f, s * 0.055f, fill)
                c.drawCircle(s * 0.74f, s * 0.51f, s * 0.055f, fill)
            }
            "pc" -> {
                c.drawRoundRect(RectF(s * 0.16f, s * 0.22f, s * 0.84f, s * 0.66f), s * 0.08f, s * 0.08f, stroke)
                c.drawLine(s * 0.30f, s * 0.78f, s * 0.70f, s * 0.78f, stroke)
                c.drawLine(cx, s * 0.66f, cx, s * 0.78f, stroke)
            }
            else -> {
                c.drawCircle(cx, cy, r, stroke)
            }
        }
        return BitmapDrawable(context.resources, bmp)
    }
}
