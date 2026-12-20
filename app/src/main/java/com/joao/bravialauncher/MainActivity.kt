// 1) Fundo mais vivo e legível
    private fun applyBalancedBackgroundStyle() {
        bgBlurView?.alpha = 0.58f
        bgOverlayView?.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#55090D16"),
                Color.parseColor("#6E090D16"),
                Color.parseColor("#D9090D16")
            )
        )
    }

    // 2) Padroniza o botão Futebol com DESCUBRA e EM ALTA
    private fun syncFootballButtonStyle(refDiscover: Button?) {
        val btn = btnFootball ?: return
        refDiscover?.let {
            btn.typeface = it.typeface
            btn.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom)
            btn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                it.layoutParams?.height ?: LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(6)
            }
        }
        btn.isAllCaps = true
        btn.gravity = Gravity.CENTER
    }

    // 3) Badges visuais para emissoras / canais
    private fun createChannelBadge(channel: String): TextView {
        val lower = channel.lowercase()
        val (bgHex, fgHex, shortLabel) = when {
            "globo" in lower -> Triple("#065F46", "#ECFDF5", "GLOBO")
            "sportv" in lower -> Triple("#1E3A8A", "#DBEAFE", "SPORTV")
            "premiere" in lower -> Triple("#14532D", "#DCFCE7", "PREMIERE")
            "cazé" in lower || "caze" in lower -> Triple("#78350F", "#FEF3C7", "CAZÉTV")
            "disney" in lower -> Triple("#1D4ED8", "#EFF6FF", "DISNEY+")
            "espn" in lower -> Triple("#991B1B", "#FEE2E2", "ESPN")
            "youtube" in lower -> Triple("#7F1D1D", "#FEE2E2", "YT")
            else -> Triple("#1E293B", "#E2E8F0", channel.take(12).uppercase())
        }
        return TextView(this).apply {
            text = shortLabel
            textSize = 8.5f
            setTextColor(Color.parseColor(fgHex))
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = dp(4)
                topMargin = dp(4)
            }
        }
    }

    // 4) Card rico para a aba Futebol (escudos + placar/horário + badges de canal)
    private fun renderFootballListRich() {
        val container = contentContainer ?: return
        activeTab = "football"
        sectionTitle?.textSize = 11f
        sectionTitle?.text = "FUTEBOL"
        container.removeAllViews()

        if (footballMatches.isEmpty()) {
            addInfoCard("Nenhum jogo encontrado em jogos.json.")
            return
        }

        val ordered = footballMatches.sortedByDescending {
            it.home.contains("Flamengo", true) || it.away.contains("Flamengo", true)
        }

        ordered.forEach { match ->
            val isFla = match.home.contains("Flamengo", true) || match.away.contains("Flamengo", true)
            val live = if (isFla) currentFlamengoLive else null

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(10)
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isFocusable = true
                isFocusableInTouchMode = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor(if (isFla) "#CC2A1018" else "#CC131C2B"))
                    setStroke(dp(1), Color.parseColor(if (isFla) "#99EF4444" else "#44FFFFFF"))
                }
                setOnFocusChangeListener { v, hasFocus ->
                    val s = if (hasFocus) 1.04f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(110).start()
                }
            }

            val teamsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val homeLogo = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val awayLogo = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            val scoreText = if (live != null && (live.isLive || live.isFinished) && live.homeGoals != null && live.awayGoals != null) {
                "${live.homeGoals} x ${live.awayGoals}"
            } else {
                match.time
            }

            val centerTv = TextView(this).apply {
                text = scoreText
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            loadLogoInto(match.homeLogo.ifBlank { if (live?.homeName?.contains("Flamengo", true) == true) live.homeLogo else "" }, homeLogo)
            loadLogoInto(match.awayLogo.ifBlank { if (live?.awayName?.contains("Flamengo", true) == true) live.awayLogo else "" }, awayLogo)

            teamsRow.addView(homeLogo)
            teamsRow.addView(centerTv)
            teamsRow.addView(awayLogo)
            card.addView(teamsRow)

            card.addView(TextView(this).apply {
                text = "${match.home} x ${match.away}"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            })

            card.addView(TextView(this).apply {
                val statusExtra = if (live?.isLive == true) " • AO VIVO ${live.elapsed ?: ""}min" else ""
                text = "${match.flag} ${match.league} • ${match.date}$statusExtra"
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = 10f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })

            val badgesRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            match.channels.take(3).forEach { ch ->
                badgesRow.addView(createChannelBadge(ch))
            }
            card.addView(badgesRow)

            container.addView(card)
        }
    }