package com.anahi.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anahi.app.anim.*
import com.anahi.app.data.Motion
import com.anahi.app.ui.theme.LocalIsDark
import kotlin.math.max
import kotlin.math.min

data class ManTheme(val bg: Color, val grid: Color, val near: Color, val far: Color, val torso: Color, val head: Color, val prop: Color, val plate: Color, val bench: Color, val shadow: Color)
val ManLight = ManTheme(Color(0xFFFBF7F2), Color(0xFFE2D6C8), Color(0xFFC7826F), Color(0xFF9F6A5D), Color(0xFFB9766A), Color(0xFFD99A85), Color(0xFF4C5A52), Color(0xFF2F3A34), Color(0xFFB9A58F), Color(0x2E503C32))
val ManDark = ManTheme(Color(0xFF1B1E1C), Color(0xFF303733), Color(0xFFE3A48F), Color(0xFFB47F6E), Color(0xFFC98D7B), Color(0xFFEBB4A0), Color(0xFFC9D3CD), Color(0xFF8FA096), Color(0xFF5B5248), Color(0x59000000))

private class Item(val depth: Float, val fn: DrawScope.() -> Unit)

/** Dibuja el maniquí (misma lógica de profundidad/props que la versión web). */
fun DrawScope.drawMannequin(P: Map<String, V3>, cam: Camera, th: ManTheme, props: List<String>) {
    val w = size.width; val h = size.height
    drawRect(th.bg)
    fun pr(p: V3) = project(p, cam, w, h)
    for (r in listOf(0.6f, 1.0f, 1.4f)) {
        val path = Path()
        for (a in 0..64) {
            val ang = a / 64f * 2 * Math.PI.toFloat()
            val q = pr(V3(kotlin.math.cos(ang) * r, 0f, kotlin.math.sin(ang) * r))
            if (a == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
        }
        drawPath(path, th.grid, style = Stroke(1.dp.toPx()))
    }
    val pel = P.getValue("pelvis"); val sh = pr(V3(pel.x, 0f, pel.z))
    drawOval(th.shadow, Offset(sh.x - 0.42f * sh.s, sh.y - 0.12f * sh.s), Size(0.84f * sh.s, 0.24f * sh.s))

    val items = ArrayList<Item>(64)
    fun limb(a: String, b: String, width: Float, color: Color) {
        val A = pr(P.getValue(a)); val B = pr(P.getValue(b))
        items += Item((A.depth + B.depth) / 2) { drawLine(color, Offset(A.x, A.y), Offset(B.x, B.y), width * (A.s + B.s) / 2, StrokeCap.Round) }
    }
    val nearL = pr(P.getValue("shoulderL")).depth < pr(P.getValue("shoulderR")).depth
    for (k in listOf("L", "R")) {
        val col = if ((k == "L") == nearL) th.near else th.far
        limb("hip$k", "knee$k", 0.12f, col); limb("knee$k", "ankle$k", 0.095f, col); limb("heel$k", "toe$k", 0.06f, col)
        limb("shoulder$k", "elbow$k", 0.085f, col); limb("elbow$k", "wrist$k", 0.07f, col); limb("wrist$k", "hand$k", 0.06f, col)
    }
    val T = listOf("hipL", "hipR", "shoulderR", "shoulderL").map { pr(P.getValue(it)) }
    items += Item(T.map { it.depth }.average().toFloat()) {
        val path = Path().apply { moveTo(T[0].x, T[0].y); for (q in T.drop(1)) lineTo(q.x, q.y); close() }
        drawPath(path, th.torso, style = Fill)
        drawPath(path, th.torso, style = Stroke(0.12f * T[0].s, join = StrokeJoin.Round))
    }
    limb("pelvis", "neck", 0.02f, th.torso)
    val H = pr(P.getValue("head")); val N = pr(P.getValue("neck"))
    items += Item(N.depth) { drawLine(th.torso, Offset(N.x, N.y), Offset(H.x, H.y), 0.07f * N.s, StrokeCap.Round) }
    items += Item(H.depth - 0.05f) { drawCircle(th.head, Rig.headR * H.s, Offset(H.x, H.y)) }

    fun mid(a: V3, b: V3) = V3((a.x + b.x) / 2, (a.y + b.y) / 2, (a.z + b.z) / 2)
    fun bar(a: V3, b: V3, wd: Float, color: Color) {
        val A = pr(a); val B = pr(b)
        items += Item(min(A.depth, B.depth) - 0.01f) { drawLine(color, Offset(A.x, A.y), Offset(B.x, B.y), max(2f, wd * (A.s + B.s) / 2), StrokeCap.Round) }
    }
    fun disc(p: V3, r: Float, color: Color, off: Float = -0.02f) { val Q = pr(p); items += Item(Q.depth + off) { drawCircle(color, r * Q.s, Offset(Q.x, Q.y)) } }
    val hL = P.getValue("handL"); val hR = P.getValue("handR")
    for (prop in props) when (prop) {
        "mancuernas", "dumbbells" -> for (hd in listOf(hL, hR)) {
            val a = hd + V3(-0.1f, 0f, 0f); val b = hd + V3(0.1f, 0f, 0f)
            bar(a, b, 0.025f, th.prop); disc(a, 0.055f, th.plate, -0.03f); disc(b, 0.055f, th.plate, -0.03f)
        }
        "barra", "barbell" -> { val m = mid(hL, hR); val a = m + V3(-0.85f, 0f, 0f); val b = m + V3(0.85f, 0f, 0f); bar(a, b, 0.028f, th.prop); disc(a, 0.15f, th.plate, -0.05f); disc(b, 0.15f, th.plate, -0.05f) }
        "kettlebell" -> disc(mid(hL, hR) + V3(0f, -0.1f, 0f), 0.1f, th.plate, -0.04f)
        "goblet" -> disc(mid(hL, hR) + V3(0f, 0.02f, 0.02f), 0.08f, th.plate, -0.06f)
        "banco", "bench" -> {
            val mn = V3(-0.18f, 0f, -0.75f); val mx = V3(0.18f, 0.42f, 0.35f)
            val c = listOf(V3(mn.x, mn.y, mn.z), V3(mx.x, mn.y, mn.z), V3(mx.x, mx.y, mn.z), V3(mn.x, mx.y, mn.z), V3(mn.x, mn.y, mx.z), V3(mx.x, mn.y, mx.z), V3(mx.x, mx.y, mx.z), V3(mn.x, mx.y, mx.z)).map { pr(it) }
            for (f in listOf(listOf(3, 2, 6, 7), listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(0, 3, 7, 4), listOf(1, 2, 6, 5))) {
                items += Item(f.map { c[it].depth }.average().toFloat() + 0.3f) {
                    val path = Path().apply { moveTo(c[f[0]].x, c[f[0]].y); for (i in f.drop(1)) lineTo(c[i].x, c[i].y); close() }
                    drawPath(path, th.bench); drawPath(path, Color(0x1F000000), style = Stroke(1f))
                }
            }
        }
        "barra_dominadas", "pullup_bar" -> {
            val y = (hL.y + hR.y) / 2 + 0.02f; val z = (hL.z + hR.z) / 2
            bar(V3(-0.7f, y, z), V3(0.7f, y, z), 0.03f, th.prop); bar(V3(-0.7f, 0f, z), V3(-0.7f, y, z), 0.03f, th.prop); bar(V3(0.7f, 0f, z), V3(0.7f, y, z), 0.03f, th.prop)
        }
        "banda", "band" -> { val fl = V3((hL.x + hR.x) / 2, 0.02f, (hL.z + hR.z) / 2 + 0.05f); bar(hL, fl, 0.012f, Color(0xFF7FA88E)); bar(hR, fl, 0.012f, Color(0xFF7FA88E)) }
        "colchoneta", "mat" -> {
            val c = listOf(V3(-0.4f, 0.005f, -1.1f), V3(0.4f, 0.005f, -1.1f), V3(0.4f, 0.005f, 1.1f), V3(-0.4f, 0.005f, 1.1f)).map { pr(it) }
            items += Item(99f) { val path = Path().apply { moveTo(c[0].x, c[0].y); for (q in c.drop(1)) lineTo(q.x, q.y); close() }; drawPath(path, Color(0xFFA9C2B0), alpha = 0.55f) }
        }
    }
    items.sortByDescending { it.depth }
    for (it in items) it.fn(this)
}

/** Miniatura estática (fotograma representativo). */
@Composable
fun MannequinThumb(motion: Motion?, props: List<String>, modifier: Modifier = Modifier, phase: Float = 0.42f) {
    val th = if (LocalIsDark.current) ManDark else ManLight
    val data = remember(motion, phase) { motion?.let { motionPoints(it, phase).first to frameMotion(it) } }
    Canvas(modifier) {
        if (data == null) { drawRect(th.bg); return@Canvas }
        drawMannequin(data.first, data.second.copy(yawDeg = 35f, elevDeg = 10f, dist = data.second.dist * 0.85f), th, props)
    }
}

/**
 * Visor 3D interactivo: arrastrar para rotar, pellizcar para zoom, pausa, cámara lenta (0,25× / 0,5× / 1×)
 * y vistas predefinidas. Muestra la fase actual y la indicación de respiración.
 */
@Composable
fun MannequinViewer(motion: Motion, props: List<String>, modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    val th = if (LocalIsDark.current) ManDark else ManLight
    val base = remember(motion) { frameMotion(motion) }
    var yaw by remember { mutableFloatStateOf(35f) }
    var elev by remember { mutableFloatStateOf(10f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(!reduceMotion) }
    var speed by remember { mutableFloatStateOf(1f) }
    var phase by remember { mutableFloatStateOf(0.0f) }
    LaunchedEffect(playing, speed, motion) {
        var last = 0L
        while (playing) withFrameNanos { t ->
            if (last != 0L) phase = (phase + (t - last) / 1e9f / motion.duration * speed) % 1f
            last = t
        }
    }
    val (pts, sample) = remember(phase, motion) { motionPoints(motion, phase) }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.1f).clip(MaterialTheme.shapes.large).background(th.bg)) {
            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = "Animación 3D del ejercicio. Arrastrá para rotar, pellizcá para acercar." }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, z, _ ->
                            yaw -= pan.x * 0.4f; elev = (elev + pan.y * 0.25f).coerceIn(-10f, 80f); zoom = (zoom / z).coerceIn(0.5f, 2.2f)
                        }
                    },
            ) { drawMannequin(pts, base.copy(yawDeg = yaw, elevDeg = elev, dist = base.dist * 1.05f * zoom), th, props) }
            Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                Pill(sample.frame.label.ifBlank { "Movimiento" }, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                if (sample.frame.breath.isNotBlank()) { Spacer(Modifier.height(6.dp)); Pill("Respiración: ${sample.frame.breath}") }
            }
            FilledIconButton(onClick = { playing = !playing }, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pausar" else "Reproducir")
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            for (s in listOf(0.25f, 0.5f, 1f)) FilterChip(speed == s, { speed = s; playing = true }, { Text(if (s == 1f) "1×" else "${s.toString().replace('.', ',')}×") })
            Spacer(Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((n, y, e) in listOf(Triple("Frente", 0f, 8f), Triple("3/4", 35f, 10f), Triple("Lateral", 90f, 6f), Triple("Arriba", 30f, 60f)))
                AssistChip(onClick = { yaw = y; elev = e; zoom = 1f }, label = { Text(n) })
        }
        if (!playing) Slider(phase, { phase = it }, valueRange = 0f..0.999f, modifier = Modifier.fillMaxWidth())
    }
}
