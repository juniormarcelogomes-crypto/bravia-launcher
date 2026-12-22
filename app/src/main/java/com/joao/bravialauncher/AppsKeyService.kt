package com.joao.bravialauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Intercepta o botão Apps do controle antes que a TV abra a própria tela de apps.
 * Toque curto: grade de apps. Segurar: apps recentes. Nenhum conteúdo da tela é lido.
 */
class AppsKeyService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var pressed = false
    private var longSent = false

    private val longPress = Runnable {
        longSent = true
        openLauncher(recents = true)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_ALL_APPS) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (!pressed) {
                pressed = true
                longSent = false
                handler.postDelayed(longPress, LONG_PRESS_MS)
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                if (!longSent) openLauncher(recents = false)
                pressed = false
                longSent = false
            }
        }
        return true
    }

    private fun openLauncher(recents: Boolean) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_ALL_APPS)
                .putExtra(EXTRA_RECENTS, recents)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(longPress)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RECENTS = "open_recents"
        private const val LONG_PRESS_MS = 550L
    }
}
