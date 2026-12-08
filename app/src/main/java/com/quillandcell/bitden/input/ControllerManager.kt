package com.quillandcell.bitden.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import com.quillandcell.bitden.settings.GlobalSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow


/**
 * Bluetooth / USB controllers: which are connected (touch controls hide while one is),
 * per-controller button mappings, and "press a button" capture for remapping.
 */
class ControllerManager(context: Context, private val settings: GlobalSettings) : InputManager.InputDeviceListener {
    private val inputManager = context.getSystemService(InputManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _controllers = MutableStateFlow<List<Controller>>(emptyList())
    val controllers: StateFlow<List<Controller>> = _controllers.asStateFlow()

    private val _swapPlayers = MutableStateFlow(false)
    /** With two controllers: false = first connected is player 1, true = it's player 2. */
    val swapPlayers: StateFlow<Boolean> = _swapPlayers.asStateFlow()
    fun setSwapPlayers(swap: Boolean) { _swapPlayers.value = swap }

    /**
     * Player for a controller (0 = player 1): controllers are players in connection order, up
     * to [players] (2, or 5 with the multitap); extra ones also play as player 1. One
     * physical pad that Android lists twice (same descriptor) counts once.
     */
    fun portFor(deviceId: Int, players: Int = 2): Int =
        playerPort(_controllers.value, deviceId, _swapPlayers.value, players)

    private val mappings = HashMap<String, ControllerMapping>()
    private var capture: ((Controller, Int) -> Unit)? = null

    fun start() {
        inputManager?.registerInputDeviceListener(this, mainHandler)
        refresh()
    }

    fun stop() {
        inputManager?.unregisterInputDeviceListener(this)
    }

    override fun onInputDeviceAdded(deviceId: Int) = refresh()
    override fun onInputDeviceRemoved(deviceId: Int) = refresh()
    override fun onInputDeviceChanged(deviceId: Int) = refresh()

    private fun refresh() {
        _controllers.value = InputDevice.getDeviceIds().toList()
            .mapNotNull { InputDevice.getDevice(it) }
            .filter { isController(it) }
            .map { Controller(it.id, it.descriptor, it.name) }
    }

    fun mappingFor(descriptor: String): ControllerMapping =
        mappings.getOrPut(descriptor) { ControllerMapping.decode(settings.controllerMapping(descriptor)) }

    fun mappingFor(device: InputDevice?): ControllerMapping =
        device?.let { mappingFor(it.descriptor) } ?: ControllerMapping.DEFAULT

    fun setMapping(descriptor: String, mapping: ControllerMapping) {
        mappings[descriptor] = mapping
        settings.setControllerMapping(descriptor, mapping.encode())
    }

    fun resetMapping(descriptor: String) {
        mappings.remove(descriptor)
        settings.setControllerMapping(descriptor, null)
    }

    // ---- remapping: "press the button you want for X" ----

    /** The next controller button press goes to [onKey] instead of the game. */
    fun startCapture(onKey: (Controller, Int) -> Unit) {
        capture = onKey
    }

    fun cancelCapture() {
        capture = null
    }

    /** Called first for every key event (MainActivity). True if it was captured. */
    fun tryCapture(event: KeyEvent): Boolean {
        val listener = capture ?: return false
        val device = event.device ?: return false
        if (!isController(device)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            capture = null
            listener(Controller(device.id, device.descriptor, device.name), event.keyCode)
        }
        return true
    }

    companion object {
        fun isController(device: InputDevice): Boolean {
            if (device.isVirtual) return false
            val s = device.sources
            return s and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                s and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        }

        /** Human-readable key name for the remapping screen ("BUTTON_A" -> "A"). */
        fun keyName(keyCode: Int): String =
            KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_', ' ')
    }
}
