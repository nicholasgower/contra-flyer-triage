package io.github.nicholasgower.contraflyertriage.trial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Trial(val label: String, val saveEvery: Long?, val instruction: String) {
    DISTANCE(
        "1 Distance",
        1000,
        "Hold the phone about 15 cm above a flyer. Raise it slowly to arm's length, then lower it again.",
    ),
    SWEEP(
        "2 Sweep",
        3000,
        "Sweep slowly over the whole table up close, step back to see it all, then sweep again.",
    ),
    HEAT("3 Heat", null, "Keep sweeping over the table for five minutes."),
}

private val PANEL = Color.Black.copy(alpha = 0.7f)
private val LABEL = TextStyle(color = Color.White, fontSize = 13.sp, background = Color.Black)

@Composable
fun TrialScreen(
    overlay: Overlay,
    message: String?,
    running: Trial?,
    imageSize: String,
    onTrial: (Trial?) -> Unit,
    onCloseUp: () -> Unit,
    onSize: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            overlay.quads.forEach(::drawOutline)
            overlay.marks.forEach { drawMark(it, measurer) }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding(), Arrangement.SpaceBetween) {
            Text(
                message ?: overlay.status,
                Modifier.fillMaxWidth().background(PANEL).padding(8.dp),
                color = Color.White,
            )
            Column(
                Modifier.fillMaxWidth().background(PANEL).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (running != null) {
                    Text(running.instruction, color = Color.White)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ onTrial(null) }) { Text("Stop ${running.label}") }
                        if (running == Trial.SWEEP) {
                            Button(onCloseUp, enabled = message == null) { Text("Close-up") }
                        }
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Trial.entries.forEach { Button({ onTrial(it) }) { Text(it.label) } }
                        Button(onSize) { Text("Size $imageSize") }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawOutline(quad: List<Vec2>) {
    val path = Path().apply {
        moveTo(quad[0].x, quad[0].y)
        quad.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, Color.Cyan, style = Stroke(3.dp.toPx()))
}

private fun DrawScope.drawMark(mark: Mark, measurer: TextMeasurer) {
    val at = Offset(mark.at.x, mark.at.y)
    if (at.x !in 0f..size.width || at.y !in 0f..size.height) return
    if (!mark.isDate) {
        drawCircle(Color.Black, 4.dp.toPx(), at)
        drawCircle(Color.White, 2.dp.toPx(), at)
        return
    }
    drawCircle(Color.Black, 11.dp.toPx(), at)
    drawCircle(Color.Magenta, 8.dp.toPx(), at)
    val label = measurer.measure(mark.text.take(24), LABEL, maxLines = 1)
    drawText(label, topLeft = at + Offset(12.dp.toPx(), -label.size.height / 2f))
}
