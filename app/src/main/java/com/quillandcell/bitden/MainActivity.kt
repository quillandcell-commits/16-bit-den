package com.quillandcell.bitden

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.quillandcell.bitden.emu.EmulatorState
import androidx.lifecycle.lifecycleScope
import com.quillandcell.bitden.input.ControllerManager
import com.quillandcell.bitden.input.GamepadInput
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.quillandcell.bitden.ui.DenApp
import com.quillandcell.bitden.ui.theme.DenTheme

class MainActivity : ComponentActivity() {

    private val app get() = application as DenApplication

    private val gamepad by lazy {
        GamepadInput(
            app.controllers,
            object : GamepadInput.Listener {
                override fun onButtons(port: Int, mask: Int) = app.session.setGamepadMask(port, mask)
                override fun onRewind(held: Boolean) = app.session.setRewinding(held)
                override fun onFastForward(held: Boolean) = app.session.setFastForward(held)
                override fun onMenu() = app.session.requestQuickMenu()
                override fun onQuickSave() { app.appScope.launch { app.session.quickSave() } }
                override fun onQuickLoad() { app.appScope.launch { app.session.quickLoad() } }
            },
            portOf = { deviceId -> app.controllers.portFor(deviceId, app.session.players()) },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge() // draw behind status/navigation bars; screens apply WindowInsets
        super.onCreate(savedInstanceState)
        app.controllers.start()
        // Players swapped, a controller (dis)connected or a multitap plugged in: nothing may
        // stay held on the old port.
        lifecycleScope.launch {
            val ports = app.session.state.map { (it as? EmulatorState.Running)?.ports }.distinctUntilChanged()
            combine(app.controllers.controllers, app.controllers.swapPlayers, ports) { c, s, p -> Triple(c, s, p) }
                .drop(1)
                .collect { gamepad.reset() }
        }
        setContent {
            DenTheme {
                DenApp(app)
            }
        }
    }

    override fun onDestroy() {
        app.controllers.stop()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        app.session.setAppVisible(true, app.appScope)
        // Purchases can complete while we're away (pending payments, another device).
        app.proStore.refresh()
    }

    override fun onPause() {
        gamepad.reset() // nothing stays "held" while we're in the background
        // Pauses a running game, and makes a game that is still loading start paused.
        app.session.setAppVisible(false, app.appScope)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A menu/dialog window took the keys: their key-ups won't reach us, so let go of
        // everything now instead of leaving a button stuck down.
        if (!hasFocus) gamepad.reset()
    }

    private val gameRunning get() = app.session.state.value is EmulatorState.Running

    // RestrictedApi: lint flags overriding ComponentActivity.dispatchKeyEvent, which AndroidX
    // marks @RestrictTo but is the documented way to see every key before the UI does.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // "Press a button" while remapping a controller wins over everything else.
        if (app.controllers.tryCapture(event)) return true
        // While a game runs, controller buttons go to the game, not the UI.
        if (gameRunning && gamepad.onKeyEvent(event)) return true
        // In the library (no game running): A = select, B = back, so a controller (or a
        // handheld like a Retroid) can browse and launch games with the D-pad.
        if (!gameRunning) uiKeyFor(event)?.let { return it }
        return super.dispatchKeyEvent(event)
    }

    @SuppressLint("RestrictedApi")
    private fun uiKeyFor(event: KeyEvent): Boolean? {
        val device = event.device ?: return null
        if (!ControllerManager.isController(device)) return null
        return when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A ->
                super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (event.action == KeyEvent.ACTION_UP) onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> null
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (gameRunning && gamepad.onMotionEvent(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }
}
