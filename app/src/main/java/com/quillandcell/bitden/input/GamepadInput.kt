package com.quillandcell.bitden.input

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Turns controller key / axis events into SNES buttons and hotkeys, using each controller's
 * own mapping (ControllerManager).
 *
 * Players: the first controller is player 1, the next player 2 (and 3-5 with the multitap);
 * [portOf] decides. Hotkeys work from any controller.
 *
 * Hotkeys (defaults, remappable): L2 = hold to rewind, R2 = hold to fast-forward, Home/Mode =
 * Quick Menu, R3 held ½ s = quick save, L3 held ½ s = quick load. Also: L3 + R3 together, or
 * Select + Start held for 1 second, open the Quick Menu (for pads without a Home button).
 * Analog triggers count as L2 / R2 too.
 */
class GamepadInput(
    private val controllers: ControllerManager,
    private val listener: Listener,
    private val portOf: (deviceId: Int) -> Int = { 0 },
) {

    interface Listener {
        fun onButtons(port: Int, mask: Int)
        fun onRewind(held: Boolean)
        fun onFastForward(held: Boolean)
        fun onMenu()
        fun onQuickSave()
        fun onQuickLoad()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val pressed = HashMap<Long, PadAction>()   // (device, key) -> action
    private val rawDown = HashSet<Long>()               // (device, key) for combos
    private val axisMasks = HashMap<Int, Int>()          // device -> D-pad bits from hat / stick
    private val lastMasks = IntArray(PLAYERS) { -1 }
    private val holdSources = mapOf(PadAction.REWIND to HashSet<String>(), PadAction.FAST_FORWARD to HashSet<String>())
    private var comboArmed = false
    private val menuTriggers = HashSet<String>()
    private val openMenu = Runnable { listener.onMenu() }
    /** Quick save / load wait for a ½ s hold; releasing early (or a menu combo) cancels them. */
    private val pendingQuick = HashMap<Long, Runnable>()

    private fun key(deviceId: Int, keyCode: Int) = (deviceId.toLong() shl 32) or (keyCode.toLong() and 0xFFFFFFFFL)
    private fun deviceOf(key: Long) = (key shr 32).toInt()

    /** True if the event came from a controller and was used. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val device = event.device ?: return false
        if (!ControllerManager.isController(device)) return false
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount > 0) return true
        val k = key(device.id, event.keyCode)
        if (down) rawDown += k else rawDown -= k

        val action = controllers.mappingFor(device).actionFor(event.keyCode)
        if (action != null) {
            if (down) pressed[k] = action else pressed.remove(k)
            when (action) {
                PadAction.REWIND, PadAction.FAST_FORWARD -> setHold(action, "key$k", down)
                PadAction.MENU -> if (down) listener.onMenu()
                PadAction.QUICK_SAVE, PadAction.QUICK_LOAD -> quickHold(k, action, down)
                else -> pushButtons()
            }
        }
        checkCombos(device.id)
        // Swallow every controller button while playing, even unmapped ones (no accidental
        // "back" from a B button that Android would otherwise treat as BACK).
        return true
    }

    /** Hat switch / left stick = D-pad; analog triggers = L2 / R2 hotkeys. */
    fun onMotionEvent(event: MotionEvent): Boolean {
        val device = event.device ?: return false
        if (!ControllerManager.isController(device) || event.action != MotionEvent.ACTION_MOVE) return false

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val x = if (hatX != 0f) hatX else event.getAxisValue(MotionEvent.AXIS_X)
        val y = if (hatY != 0f) hatY else event.getAxisValue(MotionEvent.AXIS_Y)
        var mask = 0
        if (x < -DEAD_ZONE) mask = mask or PadBits.LEFT
        if (x > DEAD_ZONE) mask = mask or PadBits.RIGHT
        if (y < -DEAD_ZONE) mask = mask or PadBits.UP
        if (y > DEAD_ZONE) mask = mask or PadBits.DOWN
        if (mask != (axisMasks[device.id] ?: 0)) {
            axisMasks[device.id] = mask
            pushButtons()
        }

        val mapping = controllers.mappingFor(device)
        val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)) > TRIGGER
        val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)) > TRIGGER
        triggerAs(mapping.actionFor(ControllerMapping.KEYCODE_BUTTON_L2), device.id, AXIS_L, left)
        triggerAs(mapping.actionFor(ControllerMapping.KEYCODE_BUTTON_R2), device.id, AXIS_R, right)
        return true
    }

    private fun triggerAs(action: PadAction?, deviceId: Int, axis: Int, down: Boolean) {
        val k = key(deviceId, axis)
        val source = "axis$k"
        when (action) {
            PadAction.REWIND, PadAction.FAST_FORWARD -> setHold(action, source, down)
            PadAction.MENU -> {
                // Analog trigger remapped to the Quick Menu: open it on the press, once.
                val wasDown = source in menuTriggers
                if (down && !wasDown) listener.onMenu()
                if (down) menuTriggers += source else menuTriggers -= source
            }
            PadAction.QUICK_SAVE, PadAction.QUICK_LOAD -> {
                val wasDown = source in menuTriggers
                if (down != wasDown) quickHold(k, action, down)
                if (down) menuTriggers += source else menuTriggers -= source
            }
            null -> Unit
            else -> { // a trigger mapped to a SNES button
                if (down) pressed[k] = action else pressed.remove(k)
                pushButtons()
            }
        }
    }

    private fun quickHold(k: Long, action: PadAction, down: Boolean) {
        pendingQuick.remove(k)?.let(handler::removeCallbacks)
        if (!down) return
        val fire = Runnable {
            pendingQuick.remove(k)
            if (action == PadAction.QUICK_SAVE) listener.onQuickSave() else listener.onQuickLoad()
        }
        pendingQuick[k] = fire
        handler.postDelayed(fire, QUICK_HOLD_MS)
    }

    private fun cancelQuick() {
        pendingQuick.values.forEach(handler::removeCallbacks)
        pendingQuick.clear()
    }

    private fun setHold(action: PadAction, source: String, down: Boolean) {
        val sources = holdSources.getValue(action)
        val before = sources.isNotEmpty()
        if (down) sources += source else sources -= source
        val after = sources.isNotEmpty()
        if (before != after) {
            if (action == PadAction.REWIND) listener.onRewind(after) else listener.onFastForward(after)
        }
    }

    private fun checkCombos(deviceId: Int) {
        // L3 + R3: open the menu right away (and don't also quick save / load).
        if (key(deviceId, ControllerMapping.KEYCODE_BUTTON_THUMBL) in rawDown &&
            key(deviceId, ControllerMapping.KEYCODE_BUTTON_THUMBR) in rawDown
        ) {
            cancelQuick()
            listener.onMenu()
            return
        }
        // Select + Start held together for a second.
        val both = PadAction.SELECT in pressed.values && PadAction.START in pressed.values
        if (both && !comboArmed) {
            comboArmed = true
            handler.postDelayed(openMenu, COMBO_HOLD_MS)
        } else if (!both && comboArmed) {
            comboArmed = false
            handler.removeCallbacks(openMenu)
        }
    }

    private fun pushButtons() {
        val masks = IntArray(PLAYERS)
        for ((device, bits) in axisMasks) {
            val port = portOf(device).coerceIn(0, PLAYERS - 1)
            masks[port] = masks[port] or bits
        }
        for ((k, a) in pressed) {
            val port = portOf(deviceOf(k)).coerceIn(0, PLAYERS - 1)
            masks[port] = masks[port] or a.padBit
        }
        for (port in 0 until PLAYERS) {
            if (masks[port] != lastMasks[port]) {
                lastMasks[port] = masks[port]
                listener.onButtons(port, masks[port])
            }
        }
    }

    /** Forget everything held (game closed, menu opened, controller removed, players swapped). */
    fun reset() {
        if (holdSources.getValue(PadAction.REWIND).isNotEmpty()) listener.onRewind(false)
        if (holdSources.getValue(PadAction.FAST_FORWARD).isNotEmpty()) listener.onFastForward(false)
        pressed.clear()
        rawDown.clear()
        axisMasks.clear()
        holdSources.values.forEach { it.clear() }
        menuTriggers.clear()
        cancelQuick()
        handler.removeCallbacks(openMenu)
        comboArmed = false
        lastMasks.fill(-1)
        pushButtons()
    }

    private companion object {
        const val DEAD_ZONE = 0.5f
        const val TRIGGER = 0.5f
        const val COMBO_HOLD_MS = 1000L
        const val QUICK_HOLD_MS = 500L
        /** Player 1 + four more on a multitap. */
        const val PLAYERS = 5
        // Pseudo key codes for the analog triggers (outside Android's key code range).
        const val AXIS_L = 0x10000
        const val AXIS_R = 0x10001
    }
}
