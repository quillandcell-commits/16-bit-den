package com.quillandcell.bitden.ui.emulator

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.quillandcell.bitden.input.Box
import com.quillandcell.bitden.input.ControlId
import com.quillandcell.bitden.input.PadBits
import com.quillandcell.bitden.input.PadMath
import com.quillandcell.bitden.input.TouchGeometry
import com.quillandcell.bitden.input.TouchLayout
import com.quillandcell.bitden.input.TouchPoint
import com.quillandcell.bitden.input.TouchResolver
import com.quillandcell.bitden.input.TouchState
import kotlin.math.min


/**
 * The SNES touch controls, drawn over the game. One full-screen touch surface handles every
 * finger (see TouchResolver): thumbs can slide across the D-pad and the face diamond, roll
 * B -> Y+B, and hold several controls at once.
 */
@Composable
fun TouchOverlay(
    layout: TouchLayout,
    visible: Set<ControlId>,
    diagonalAssist: Boolean,
    toggleShoulders: Boolean,
    haptics: Boolean,
    fastForwardOn: Boolean,
    rewinding: Boolean,
    onTouch: (TouchState) -> Unit,
    onMenu: () -> Unit,
    onFastForward: () -> Unit,
    modifier: Modifier = Modifier,
    /** Super Scope / mouse: fingers on the picture that aren't on a control aim instead. */
    aim: TouchAim? = null,
    theme: TouchTheme = TouchTheme.LAVENDER,
) {
    val view = LocalView.current
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()
    var shown by remember { mutableStateOf(TouchState()) }
    val currentOnTouch by rememberUpdatedState(onTouch)
    val currentOnMenu by rememberUpdatedState(onMenu)
    val currentOnFastForward by rememberUpdatedState(onFastForward)
    val currentHaptics by rememberUpdatedState(haptics)
    val currentAim by rememberUpdatedState(aim)
    var rootOffset by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { rootOffset = it.positionInRoot() }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val geometry = remember(w, h, density, layout, visible) { TouchGeometry(w, h, density, layout, visible) }
        val resolver = remember { TouchResolver(geometry, diagonalAssist) }
        SideEffect {
            resolver.geometry = geometry
            resolver.diagonalAssist = diagonalAssist
            resolver.toggleShoulders = toggleShoulders
        }

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        val aimFingers = HashSet<Long>()
                        while (true) {
                            val event = awaitPointerEvent()
                            val points = ArrayList<TouchPoint>(event.changes.size)
                            for (c in event.changes) {
                                val id = c.id.value
                                val a = currentAim
                                // A finger on the picture, not on a control, aims (Super Scope / mouse).
                                val claimed = a != null && !resolver.owns(id) &&
                                    (id in aimFingers || (c.pressed && resolver.geometry.hit(c.position.x, c.position.y) == null)) &&
                                    a.onPointer(id, c.position + rootOffset, c.pressed)
                                if (claimed) {
                                    if (c.pressed) aimFingers += id else aimFingers -= id
                                } else if (c.pressed) {
                                    points += TouchPoint(id, c.position.x, c.position.y)
                                }
                            }
                            val state = resolver.update(points)
                            if (state.newlyPressed.isNotEmpty() && currentHaptics) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            }
                            if (ControlId.MENU in state.newlyPressed) currentOnMenu()
                            if (ControlId.FAST_FORWARD in state.newlyPressed) currentOnFastForward()
                            if (state != shown) shown = state
                            currentOnTouch(state)
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }
                    }
                },
        ) {
            drawControls(geometry, measurer, layout.opacity, shown, fastForwardOn, rewinding, editing = false, theme = theme)
        }

        // TalkBack: the canvas is one big touch surface, so give the tap-able buttons their own
        // accessible nodes (no pointer handling: real touches still go to the canvas below).
        A11yButton(geometry.box(ControlId.MENU), "Quick Menu") { currentOnMenu() }
        A11yButton(geometry.box(ControlId.FAST_FORWARD), if (fastForwardOn) "Stop fast-forward" else "Fast-forward") { currentOnFastForward() }
    }
}

@Composable
private fun A11yButton(box: Box?, label: String, action: () -> Unit) {
    if (box == null) return
    val density = LocalDensity.current
    with(density) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .offset { IntOffset(box.left.roundToInt(), box.top.roundToInt()) }
                .size(box.width.toDp(), box.height.toDp())
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    onClick(label = label) { action(); true }
                },
        )
    }
}

/** Draws every visible control. Shared by the live overlay and the layout editor. */
internal fun DrawScope.drawControls(
    geometry: TouchGeometry,
    measurer: TextMeasurer,
    opacity: Float,
    state: TouchState,
    fastForwardOn: Boolean,
    rewinding: Boolean,
    editing: Boolean,
    theme: TouchTheme = TouchTheme.LAVENDER,
) {
    val k = opacity / 0.55f
    val base = theme.base.copy(alpha = (theme.base.alpha * k).coerceAtMost(1f))
    val line = theme.line.copy(alpha = (theme.line.alpha * k).coerceAtMost(1f))
    val pressed = theme.pressed.copy(alpha = (theme.pressed.alpha * k).coerceAtMost(1f))
    val b = state.buttons

    for (id in ControlId.entries) {
        val box = geometry.box(id) ?: continue
        when (id) {
            ControlId.DPAD -> drawDpad(box, b, base, line, pressed)
            ControlId.FACE -> drawFace(box, b, base, line, pressed, measurer)
            ControlId.L -> pill(box, "L", b and PadBits.L != 0, base, line, pressed, measurer)
            ControlId.R -> pill(box, "R", b and PadBits.R != 0, base, line, pressed, measurer)
            ControlId.SELECT -> pill(box, "SELECT", b and PadBits.SELECT != 0, base, line, pressed, measurer, small = true)
            ControlId.START -> pill(box, "START", b and PadBits.START != 0, base, line, pressed, measurer, small = true)
            ControlId.REWIND -> round(box, "⏪", rewinding, base, line, pressed, measurer)
            ControlId.FAST_FORWARD -> round(box, "⏩", fastForwardOn, base, line, pressed, measurer)
            ControlId.MENU -> round(box, "☰", ControlId.MENU in state.active, base, line, pressed, measurer)
        }
        if (editing) {
            drawRect(
                Color.White.copy(alpha = 0.8f),
                topLeft = Offset(box.left, box.top),
                size = Size(box.width, box.height),
                style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
            )
        }
    }
}

private fun DrawScope.drawDpad(box: Box, bits: Int, base: Color, line: Color, pressed: Color) {
    val arm = box.width * 0.34f
    val c = Offset(box.centerX, box.centerY)
    val r = box.width / 2f
    // Faint disc behind the cross shows the whole touch area.
    drawCircle(base.copy(alpha = base.alpha * 0.5f), r, c)
    val corner = CornerRadius(arm * 0.18f)
    fun armRect(dx: Float, dy: Float, active: Boolean) {
        val cx = c.x + dx * (r - arm / 2f) * 0.62f
        val cy = c.y + dy * (r - arm / 2f) * 0.62f
        val size = Size(arm, arm)
        drawRoundRect(if (active) pressed else base, Offset(cx - arm / 2f, cy - arm / 2f), size, corner)
        drawRoundRect(line, Offset(cx - arm / 2f, cy - arm / 2f), size, corner, style = Stroke(2f))
    }
    armRect(0f, -1f, bits and PadBits.UP != 0)
    armRect(0f, 1f, bits and PadBits.DOWN != 0)
    armRect(-1f, 0f, bits and PadBits.LEFT != 0)
    armRect(1f, 0f, bits and PadBits.RIGHT != 0)
    drawRect(base, Offset(c.x - arm / 2f, c.y - arm / 2f), Size(arm, arm))
}

private fun DrawScope.drawFace(box: Box, bits: Int, base: Color, line: Color, pressed: Color, measurer: TextMeasurer) {
    val size = box.width
    val radius = size * PadMath.FACE_BUTTON_OFFSET * 0.62f
    val labels = mapOf(PadBits.X to "X", PadBits.A to "A", PadBits.B to "B", PadBits.Y to "Y")
    for ((bit, offset) in PadMath.faceButtonCenters(size)) {
        val c = Offset(box.centerX + offset.first, box.centerY + offset.second)
        val active = bits and bit != 0
        drawCircle(if (active) pressed else base, radius, c)
        drawCircle(line, radius, c, style = Stroke(2.5f))
        label(labels.getValue(bit), c, radius * 0.9f, line, measurer)
    }
}

private fun DrawScope.pill(
    box: Box, text: String, active: Boolean, base: Color, line: Color, pressed: Color,
    measurer: TextMeasurer, small: Boolean = false,
) {
    val corner = CornerRadius(min(box.width, box.height) / 2f)
    drawRoundRect(if (active) pressed else base, Offset(box.left, box.top), Size(box.width, box.height), corner)
    drawRoundRect(line, Offset(box.left, box.top), Size(box.width, box.height), corner, style = Stroke(2f))
    label(text, Offset(box.centerX, box.centerY), box.height * (if (small) 0.42f else 0.55f), line, measurer)
}

private fun DrawScope.round(box: Box, text: String, active: Boolean, base: Color, line: Color, pressed: Color, measurer: TextMeasurer) {
    val r = min(box.width, box.height) / 2f
    val c = Offset(box.centerX, box.centerY)
    drawCircle(if (active) pressed else base, r, c)
    drawCircle(line, r, c, style = Stroke(2f))
    label(text, c, r * 0.9f, line, measurer)
}

private fun DrawScope.label(text: String, center: Offset, heightPx: Float, color: Color, measurer: TextMeasurer) {
    val fontSize = (heightPx / density / fontScale).sp
    val layout = measurer.measure(text, TextStyle(color = color, fontSize = fontSize, fontWeight = FontWeight.Bold))
    drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
}
