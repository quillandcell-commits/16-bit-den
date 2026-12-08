package com.quillandcell.bitden.input

/** A connected game controller. [descriptor] is stable across reconnects (mappings use it). */
data class Controller(val deviceId: Int, val descriptor: String, val name: String)

/** What can be plugged into a SNES controller port. [nativeId] is the libretro device id. */
enum class PortDevice(val label: String, val nativeId: Int, val inPort1: Boolean, val inPort2: Boolean) {
    GAMEPAD("Controller", 1, inPort1 = true, inPort2 = true),
    MOUSE("Mouse", 2, inPort1 = true, inPort2 = true),
    MULTITAP("Multitap (players 2–5)", (1 shl 8) or 1, inPort1 = false, inPort2 = true),
    SUPER_SCOPE("Light gun", (1 shl 8) or 4, inPort1 = false, inPort2 = true),
}

/** The devices in both ports for one game. Most games: two controllers. */
data class PortDevices(val port1: PortDevice = PortDevice.GAMEPAD, val port2: PortDevice = PortDevice.GAMEPAD) {

    /** How many controller players the game can have (1, 2, or 5 with the multitap). */
    val players: Int get() = when (port2) {
        PortDevice.GAMEPAD -> 2
        PortDevice.MULTITAP -> 5
        else -> 1
    }

    val usesTouchAim: Boolean get() = port1 == PortDevice.MOUSE || port2 == PortDevice.MOUSE || port2 == PortDevice.SUPER_SCOPE

    fun encode(): String = "${port1.name},${port2.name}"

    companion object {
        val DEFAULT = PortDevices()

        fun decode(text: String?): PortDevices {
            val parts = text?.split(',') ?: return DEFAULT
            if (parts.size != 2) return DEFAULT
            val p1 = PortDevice.entries.firstOrNull { it.name == parts[0] && it.inPort1 } ?: return DEFAULT
            val p2 = PortDevice.entries.firstOrNull { it.name == parts[1] && it.inPort2 } ?: return DEFAULT
            return PortDevices(p1, p2)
        }
    }
}

/**
 * Player (0 = player 1 ... 4 = player 5) for the controller [deviceId]. Controllers are
 * players in connection order; those beyond [players] also play as player 1. One physical pad
 * that Android lists twice (same descriptor) counts once. [swap] swaps players 1 and 2.
 */
fun playerPort(controllers: List<Controller>, deviceId: Int, swap: Boolean, players: Int = 2): Int {
    val pads = controllers.map { it.descriptor }.distinct()
    val descriptor = controllers.firstOrNull { it.deviceId == deviceId }?.descriptor ?: return 0
    val index = pads.indexOf(descriptor)
    if (index < 0 || index >= players) return 0
    if (swap && players >= 2 && pads.size >= 2 && index <= 1) return 1 - index
    return index
}
