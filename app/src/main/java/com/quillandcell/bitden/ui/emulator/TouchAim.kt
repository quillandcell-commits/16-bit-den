package com.quillandcell.bitden.ui.emulator

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.emu.NativeBridge
import com.quillandcell.bitden.input.AimMath
import com.quillandcell.bitden.input.MouseTracker
import com.quillandcell.bitden.ui.DenViewModel

enum class AimMode { NONE, SUPER_SCOPE, MOUSE }

/**
 * Touching the game picture as a Super Scope (aim where you touch, touching = trigger) or as a
 * mouse (slide to move, quick tap = left click). Fed by TouchOverlay with every finger that is
 * not on a touch control; positions are in root coordinates.
 */
class TouchAim(private val vm: DenViewModel) {
    var mode: AimMode = AimMode.NONE
    /** Lines in the picture as shown: 224 (overscan cropped) or 239. */
    var lines: Int = 224
    /** Top-left of the game view in root coordinates. */
    var gameViewOrigin: Offset = Offset.Zero

    /** Super Scope extra buttons (1 cursor, 2 turbo, 4 pause) / mouse buttons (1 left, 2 right). */
    var heldButtons: Int = 0
        set(value) { field = value; publish() }

    private var finger: Long? = null
    private var last = Offset.Zero
    private var downAt = 0L
    private var travelled = 0f
    private var aimX = 0
    private var aimY = 0
    private var aimDown = false
    private var tapClickUntil = 0L
    private val mouse = MouseTracker()

    private fun picture(): Rect? {
        val v = runCatching { NativeBridge.nativeViewport() }.getOrNull() ?: return null
        if (v.size < 4 || v[2] <= 0 || v[3] <= 0) return null
        return Rect(gameViewOrigin.x + v[0], gameViewOrigin.y + v[1], gameViewOrigin.x + v[0] + v[2], gameViewOrigin.y + v[1] + v[3])
    }

    /** True if this finger was taken for aiming (so it is not a touch-control press). */
    fun onPointer(id: Long, pos: Offset, pressed: Boolean): Boolean {
        if (mode == AimMode.NONE) return false
        val active = finger
        if (pressed && active == null) {
            val rect = picture() ?: return false
            if (!rect.contains(pos)) return false
            finger = id
            last = pos
            downAt = SystemClock.uptimeMillis()
            travelled = 0f
            mouse.reset()
            if (mode == AimMode.SUPER_SCOPE) aim(pos, rect, down = true)
            return true
        }
        if (active != id) return false
        if (pressed) {
            val d = pos - last
            travelled += d.getDistance()
            last = pos
            when (mode) {
                AimMode.SUPER_SCOPE -> picture()?.let { aim(pos, it, down = true) }
                AimMode.MOUSE -> picture()?.let { val (dx, dy) = mouse.move(d.x, d.y, it.width); vm.addMouseMotion(dx, dy) }
                AimMode.NONE -> Unit
            }
        } else {
            finger = null
            when (mode) {
                AimMode.SUPER_SCOPE -> { aimDown = false; publish() }
                AimMode.MOUSE -> if (SystemClock.uptimeMillis() - downAt < TAP_MS && travelled < TAP_SLOP_PX) {
                    // A quick tap is a left click: hold the button for a few frames.
                    tapClickUntil = SystemClock.uptimeMillis() + CLICK_MS
                    publish()
                    vm.afterDelay(CLICK_MS) { publish() }
                }
                AimMode.NONE -> Unit
            }
        }
        return true
    }

    private fun aim(pos: Offset, rect: Rect, down: Boolean) {
        val (x, y) = AimMath.scopePoint((pos.x - rect.left) / rect.width, (pos.y - rect.top) / rect.height, lines)
        aimX = x
        aimY = y
        aimDown = down
        publish()
    }

    private fun publish() {
        when (mode) {
            AimMode.SUPER_SCOPE -> vm.setPointer(aimX, aimY, aimDown, heldButtons)
            AimMode.MOUSE -> {
                val tap = if (SystemClock.uptimeMillis() < tapClickUntil) 1 else 0
                vm.setMouseButtons(heldButtons or tap)
            }
            AimMode.NONE -> Unit
        }
    }

    fun reset() {
        finger = null
        aimDown = false
        heldButtons = 0
    }

    private companion object {
        const val TAP_MS = 200L
        const val TAP_SLOP_PX = 24f
        const val CLICK_MS = 80L
    }
}

/** On-screen buttons for the Super Scope (Cursor / Turbo / Pause) or the mouse (Left / Right). */
@Composable
fun AimButtons(aim: TouchAim, modifier: Modifier = Modifier) {
    val buttons = when (aim.mode) {
        AimMode.SUPER_SCOPE -> listOf("Cursor" to 1, "Turbo" to 2, "Pause" to 4)
        AimMode.MOUSE -> listOf("Left click" to 1, "Right click" to 2)
        AimMode.NONE -> return
    }
    var held by remember { mutableIntStateOf(0) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { (label, bit) ->
            val on = held and bit != 0
            Box(
                Modifier
                    .sizeIn(minWidth = 64.dp, minHeight = 48.dp)
                    .background(if (on) Color(0xCCB9A7F5) else Color(0x66000000), RoundedCornerShape(24.dp))
                    .semantics { role = Role.Button }
                    .pointerInput(bit) {
                        detectTapGestures(onPress = {
                            held = held or bit
                            aim.heldButtons = held
                            tryAwaitRelease()
                            held = held and bit.inv()
                            aim.heldButtons = held
                        })
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White)
            }
        }
    }
}
