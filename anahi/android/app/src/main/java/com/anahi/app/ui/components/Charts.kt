package com.anahi.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anahi.app.domain.fmt
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class ChartPoint(val label: String, val value: Double?)

/**
 * Gráfico de una serie (líneas o barras) con eje único, línea de meta, tooltip al tocar/arrastrar
 * y vista de tabla. Sigue las reglas de dataviz: línea de 2 dp, extremos de barra redondeados de 4 dp.
 */
@Composable
fun SeriesChart(
    points: List<ChartPoint>, color: Color, unit: String, name: String, modifier: Modifier = Modifier,
    bars: Boolean = false, target: Double? = null, targetLabel: String? = null, height: Int = 180,
) {
    var showTable by remember { mutableStateOf(false) }
    var sel by remember(points) { mutableStateOf<Int?>(null) }
    val tm = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val tipBg = MaterialTheme.colorScheme.inverseSurface
    val tipInk = MaterialTheme.colorScheme.inverseOnSurface
    val vals = points.mapNotNull { it.value }
    Column(modifier) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            val last = points.lastOrNull { it.value != null }
            Text(
                sel?.let { i -> points.getOrNull(i)?.let { "${it.label}: ${it.value?.let { v -> fmt(v) + " " + unit } ?: "sin datos"}" } }
                    ?: last?.let { "Último: ${fmt(it.value!!)} $unit" } ?: "Sin datos todavía",
                style = MaterialTheme.typography.bodyMedium, color = ink, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showTable = !showTable }) { Text(if (showTable) "Ver gráfico" else "Ver tabla") }
        }
        if (showTable) {
            Column(Modifier.fillMaxWidth()) {
                points.filter { it.value != null }.takeLast(14).forEach {
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(it.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${fmt(it.value!!)} $unit", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (vals.isEmpty()) Muted("Sin datos")
            }
            return@Column
        }
        val desc = "$name: " + points.filter { it.value != null }.takeLast(7).joinToString { "${it.label} ${fmt(it.value!!)} $unit" }
        Canvas(
            Modifier.fillMaxWidth().height(height.dp).semantics { contentDescription = desc }
                .pointerInput(points) {
                    fun idx(x: Float): Int { val left = 36.dp.toPx(); val w = size.width - left - 8.dp.toPx(); val step = w / max(1, points.size); return ((x - left) / step).toInt().coerceIn(0, points.lastIndex) }
                    detectTapGestures { o -> sel = idx(o.x).takeIf { it != sel } }
                }
                .pointerInput(points) {
                    fun idx(x: Float): Int { val left = 36.dp.toPx(); val w = size.width - left - 8.dp.toPx(); val step = w / max(1, points.size); return ((x - left) / step).toInt().coerceIn(0, points.lastIndex) }
                    detectHorizontalDragGestures(onDragEnd = {}) { ch, _ -> sel = idx(ch.position.x) }
                },
        ) {
            if (points.isEmpty()) return@Canvas
            val left = 36.dp.toPx(); val right = 8.dp.toPx(); val top = 10.dp.toPx(); val bottom = 22.dp.toPx()
            val w = size.width - left - right; val h = size.height - top - bottom
            var lo = (vals + listOfNotNull(target)).minOrNull() ?: 0.0
            var hi = (vals + listOfNotNull(target)).maxOrNull() ?: 1.0
            if (bars) lo = 0.0 else { val pad = max((hi - lo) * 0.15, 0.5); lo -= pad; hi += pad }
            if (hi - lo < 1e-6) hi = lo + 1
            val ticks = niceTicks(lo, hi)
            lo = min(lo, ticks.first()); hi = max(hi, ticks.last())
            fun y(v: Double) = top + h - ((v - lo) / (hi - lo) * h).toFloat()
            val step = w / points.size
            fun x(i: Int) = left + step * i + step / 2
            val small = TextStyle(fontSize = 10.sp, color = ink)
            for (t in ticks) {
                drawLine(grid, Offset(left, y(t)), Offset(left + w, y(t)), 1f)
                val l = tm.measure(compact(t), small)
                drawText(l, topLeft = Offset(left - l.size.width - 6.dp.toPx(), y(t) - l.size.height / 2))
            }
            // Etiquetas de eje X sin colisiones
            val every = max(1, ceil(points.size / max(1f, w / 44.dp.toPx())).toInt())
            points.forEachIndexed { i, p ->
                if ((points.lastIndex - i) % every != 0) return@forEachIndexed
                val l = tm.measure(p.label, small)
                drawText(l, topLeft = Offset((x(i) - l.size.width / 2).coerceIn(0f, size.width - l.size.width), top + h + 6.dp.toPx()))
            }
            if (target != null) {
                drawLine(text.copy(alpha = 0.55f), Offset(left, y(target)), Offset(left + w, y(target)), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                targetLabel?.let {
                    val l = tm.measure(it, small.copy(color = text))
                    val ty = y(target) - l.size.height - 2.dp.toPx()
                    drawRect(surface, Offset(left + w - l.size.width - 6.dp.toPx(), ty), Size(l.size.width + 4.dp.toPx(), l.size.height.toFloat()))
                    drawText(l, topLeft = Offset(left + w - l.size.width - 4.dp.toPx(), ty))
                }
            }
            if (bars) {
                val bw = min(step * 0.62f, 26.dp.toPx())
                points.forEachIndexed { i, p ->
                    val v = p.value ?: return@forEachIndexed
                    val yt = y(v); val y0 = y(0.0)
                    val c = if (sel == null || sel == i) color else color.copy(alpha = 0.45f)
                    val r = min(4.dp.toPx(), (y0 - yt) / 2)
                    drawRoundRect(c, Offset(x(i) - bw / 2, yt), Size(bw, y0 - yt + r), CornerRadius(r, r))
                    drawRect(c, Offset(x(i) - bw / 2, y0 - r), Size(bw, r))
                }
            } else {
                val path = Path(); var started = false
                points.forEachIndexed { i, p ->
                    val v = p.value ?: return@forEachIndexed
                    if (!started) { path.moveTo(x(i), y(v)); started = true } else path.lineTo(x(i), y(v))
                }
                drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                // Marcadores solo si hay espacio (evita que la serie parezca punteada)
                if (step >= 14.dp.toPx()) points.forEachIndexed { i, p ->
                    val v = p.value ?: return@forEachIndexed
                    drawCircle(surface, 5.dp.toPx(), Offset(x(i), y(v)))
                    drawCircle(color, 3.5.dp.toPx(), Offset(x(i), y(v)))
                } else points.indexOfLast { it.value != null }.takeIf { it >= 0 }?.let { i ->
                    drawCircle(surface, 5.dp.toPx(), Offset(x(i), y(points[i].value!!)))
                    drawCircle(color, 3.5.dp.toPx(), Offset(x(i), y(points[i].value!!)))
                }
            }
            sel?.let { i ->
                val p = points.getOrNull(i) ?: return@let
                drawLine(text.copy(alpha = 0.35f), Offset(x(i), top), Offset(x(i), top + h), 1f)
                val v = p.value ?: return@let
                drawCircle(color, 5.dp.toPx(), Offset(x(i), y(v)))
                val l = tm.measure("${fmt(v)} $unit", TextStyle(fontSize = 12.sp, color = tipInk))
                val bx = (x(i) - l.size.width / 2 - 6.dp.toPx()).coerceIn(0f, size.width - l.size.width - 12.dp.toPx())
                val by = max(0f, y(v) - l.size.height - 16.dp.toPx())
                drawRoundRect(tipBg, Offset(bx, by), Size(l.size.width + 12.dp.toPx(), l.size.height + 6.dp.toPx()), CornerRadius(6.dp.toPx()))
                drawText(l, topLeft = Offset(bx + 6.dp.toPx(), by + 3.dp.toPx()))
            }
        }
    }
}

private fun compact(v: Double): String = if (abs(v) >= 1000) fmt(Math.round(v / 100) / 10.0) + "k" else fmt(Math.round(v * 10) / 10.0)

fun niceTicks(lo: Double, hi: Double, n: Int = 4): List<Double> {
    val raw = (hi - lo) / n
    val mag = Math.pow(10.0, floor(Math.log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
    val start = floor(lo / step) * step
    return generateSequence(start) { it + step }.takeWhile { it <= hi + step * 0.999 }.toList()
}
