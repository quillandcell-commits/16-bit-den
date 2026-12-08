package com.quillandcell.bitden.ui.emulator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.quillandcell.bitden.input.ControlId
import com.quillandcell.bitden.input.Placement
import com.quillandcell.bitden.input.TouchGeometry
import com.quillandcell.bitden.input.TouchLayout
import com.quillandcell.bitden.input.TouchState

/**
 * Drag controls where you want them; size and see-through sliders; one-tap reset.
 * Edits the layout for the current orientation only (portrait and landscape are separate).
 */
@Composable
fun LayoutEditor(
    initial: TouchLayout,
    landscape: Boolean,
    onSave: (TouchLayout) -> Unit,
    onCancel: () -> Unit,
    theme: TouchTheme = TouchTheme.LAVENDER,
) {
    var layout by remember(initial) { mutableStateOf(initial) }
    var dragging by remember { mutableStateOf<ControlId?>(null) }
    val density = LocalDensity.current.density
    val measurer = rememberTextMeasurer()

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val geometry = TouchGeometry(w, h, density, layout)

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(w, h) {
                    detectDragGestures(
                        onDragStart = { pos -> dragging = TouchGeometry(w, h, density, layout).hit(pos.x, pos.y) },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null },
                        onDrag = { change, delta ->
                            val id = dragging ?: return@detectDragGestures
                            change.consume()
                            val p = layout.placement(id)
                            layout = layout.moved(id, Placement(p.x + delta.x / w, p.y + delta.y / h))
                        },
                    )
                },
        ) {
            drawControls(geometry, measurer, layout.opacity, TouchState(), fastForwardOn = false, rewinding = false, editing = true, theme = theme)
        }

        Card(Modifier.align(Alignment.TopCenter).widthIn(max = 360.dp).padding(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (landscape) "Landscape layout" else "Portrait layout", style = MaterialTheme.typography.titleMedium)
                Text("Drag any control to move it.", style = MaterialTheme.typography.bodySmall)
                Text("Size", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = layout.scale,
                    onValueChange = { layout = layout.copy(scale = it) },
                    valueRange = TouchLayout.MIN_SCALE..TouchLayout.MAX_SCALE,
                )
                Text("Visibility", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = layout.opacity,
                    onValueChange = { layout = layout.copy(opacity = it) },
                    valueRange = TouchLayout.MIN_OPACITY..TouchLayout.MAX_OPACITY,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { layout = TouchLayout.default(landscape) }) { Text("Reset") }
                    Box(Modifier.weight(1f))
                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                    Button(onClick = { onSave(layout) }) { Text("Save") }
                }
            }
        }
    }
}
