package com.quillandcell.bitden.input

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerPortTest {
    private val pad1 = Controller(deviceId = 5, descriptor = "aaa", name = "8BitDo")
    private val pad1Twin = Controller(deviceId = 6, descriptor = "aaa", name = "8BitDo") // same pad listed twice
    private val pad2 = Controller(deviceId = 9, descriptor = "bbb", name = "Xbox")
    private val pad3 = Controller(deviceId = 12, descriptor = "ccc", name = "DualSense")

    @Test
    fun oneControllerIsAlwaysPlayerOne() {
        assertEquals(0, playerPort(listOf(pad1), 5, swap = false))
        assertEquals(0, playerPort(listOf(pad1), 5, swap = true))
        assertEquals("a pad Android lists twice is still one player", 0, playerPort(listOf(pad1, pad1Twin), 6, swap = false))
    }

    @Test
    fun secondControllerIsPlayerTwoAndSwapWorks() {
        val both = listOf(pad1, pad1Twin, pad2)
        assertEquals(0, playerPort(both, 5, swap = false))
        assertEquals(0, playerPort(both, 6, swap = false))
        assertEquals(1, playerPort(both, 9, swap = false))
        assertEquals(1, playerPort(both, 5, swap = true))
        assertEquals(0, playerPort(both, 9, swap = true))
    }

    @Test
    fun extraControllersAndUnknownDevicesPlayAsPlayerOne() {
        val three = listOf(pad1, pad2, pad3)
        assertEquals(0, playerPort(three, 12, swap = false))
        assertEquals(0, playerPort(three, 999, swap = false))
    }

    @Test
    fun multitapGivesUpToFivePlayers() {
        val pads = (1..6).map { Controller(deviceId = it, descriptor = "d$it", name = "Pad $it") }
        assertEquals((0..4).toList() + 0, pads.map { playerPort(pads, it.deviceId, swap = false, players = 5) })
        assertEquals(1, playerPort(pads, 1, swap = true, players = 5))
        assertEquals(2, playerPort(pads, 3, swap = true, players = 5))
    }

    @Test
    fun withASuperScopeOrMouseInPort2EveryControllerIsPlayerOne() {
        val both = listOf(pad1, pad2)
        assertEquals(0, playerPort(both, 9, swap = false, players = 1))
        assertEquals(0, playerPort(both, 5, swap = true, players = 1))
    }

    @Test
    fun portDevicesRoundTripAndRejectImpossibleCombos() {
        val scope = PortDevices(PortDevice.GAMEPAD, PortDevice.SUPER_SCOPE)
        assertEquals(scope, PortDevices.decode(scope.encode()))
        assertEquals(1, scope.players)
        assertEquals(5, PortDevices(port2 = PortDevice.MULTITAP).players)
        assertEquals(PortDevices.DEFAULT, PortDevices.decode("MULTITAP,GAMEPAD")) // no multitap in port 1
        assertEquals(PortDevices.DEFAULT, PortDevices.decode("junk"))
        assertEquals(PortDevices.DEFAULT, PortDevices.decode(null))
        assertEquals(true, PortDevices(PortDevice.MOUSE).usesTouchAim)
        assertEquals(false, PortDevices.DEFAULT.usesTouchAim)
    }
}
