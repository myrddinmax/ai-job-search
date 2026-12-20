package com.anahi.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.media.Images
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import com.anahi.app.ui.theme.LocalDataColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ProgressData(
    val days: List<String>, val kcal: List<Double?>, val protein: List<Double?>, val water: List<Double?>, val sleep: List<Double?>, val weight: List<ChartPoint>,
    val weeklyWorkouts: List<ChartPoint>, val adherence: Map<String, Int>, val targets: Targets, val bodies: List<Rec<BodyEntry>>, val workouts: Int,
    val weightChange: Double?, val latest: Double?, val bmi: Bmi?,
)

suspend fun loadProgress(repo: Repository, daysBack: Int): ProgressData {
    val end = today(); val start = end.plusDays(-(daysBack - 1L))
    val p = repo.profileNow()
    val foods = repo.range(Col.FOOD, FoodEntry.serializer(), start, end).map { it.value }
    val water = repo.range(Col.WATER, WaterEntry.serializer(), start, end).map { it.value }
    val sleep = repo.range(Col.SLEEP, SleepEntry.serializer(), start, end).map { it.value }
    val wos = repo.range(Col.WORKOUT, Workout.serializer(), start, end).map { it.value }.filter { it.status == "completado" }
    val plans = repo.range(Col.PLAN, PlanEntry.serializer(), start, end).map { it.value }
    val bodies = repo.all(Col.BODY, BodyEntry.serializer()).sortedBy { it.value.date }
    val lw = bodies.lastOrNull { it.value.weightKg != null }?.value?.weightKg
    val t = computeTargets(p, lw)
    val days = (0 until daysBack).map { start.plusDays(it.toLong()) }
    val logged = foods.map { it.date }.toSet()
    val kcal = days.map { d -> if (d in logged) foods.filter { it.date == d }.sumOf { it.kcal } else null }
    val prot = days.map { d -> if (d in logged) foods.filter { it.date == d }.sumOf { it.protein } else null }
    val wat = days.map { d -> water.filter { it.date == d }.sumOf { it.ml }.takeIf { it > 0 } }
    val sl = days.map { d -> sleep.lastOrNull { it.date == d }?.hours }
    val wpts = bodies.filter { it.value.weightKg != null && it.value.date >= start }.map { ChartPoint(LocalDate.parse(it.value.date).let { d -> "${d.dayOfMonth}/${d.monthValue}" }, it.value.weightKg) }
    val weeks = (daysBack + 6) / 7
    val weekly = (0 until weeks).map { w ->
        val a = end.plusDays(-(7L * (weeks - w)) + 1); val b = a.plusDays(6)
        ChartPoint(LocalDate.parse(a).let { "${it.dayOfMonth}/${it.monthValue}" }, wos.count { it.date in a..b }.toDouble())
    }
    val kDays = kcal.filterNotNull()
    val adherence = linkedMapOf(
        "Calorías en rango (±10%)" to if (kDays.isEmpty()) 0 else kDays.count { kotlin.math.abs(it - t.kcal) <= t.kcal * 0.1 } * 100 / kDays.size,
        "Proteína ≥ 90%" to if (prot.filterNotNull().isEmpty()) 0 else prot.filterNotNull().count { it >= t.protein * 0.9 } * 100 / prot.filterNotNull().size,
        "Agua cumplida" to wat.count { (it ?: 0.0) >= t.waterMl } * 100 / daysBack,
        "Entrenamientos hechos" to if (plans.isEmpty()) (if (wos.isEmpty()) 0 else 100) else minOf(100, wos.size * 100 / plans.size),
        "Días con registro" to logged.size * 100 / daysBack,
    )
    val inRange = bodies.mapNotNull { b -> b.value.weightKg?.let { b.value.date to it } }.filter { it.first >= start }
    val change = if (inRange.size >= 2) r1(inRange.last().second - inRange.first().second) else null
    return ProgressData(days, kcal, prot, wat, sl, wpts, weekly, adherence, t, bodies, wos.size, change, lw, bmi(lw ?: p.weightKg, p.heightCm))
}

@Composable
fun ProgressScreen() {
    val app = LocalApp.current; val dc = LocalDataColors.current; val scope = rememberCoroutineScope(); val toast = LocalSnack.current
    var range by remember { mutableIntStateOf(30) }
    var refresh by remember { mutableIntStateOf(0) }
    val bodyFlow by remember { app.repo.observe(Col.BODY, BodyEntry.serializer()) }.collectAsState(initial = emptyList())
    val data by produceState<ProgressData?>(null, range, refresh, bodyFlow) { value = loadProgress(app.repo, range) }
    var addBody by remember { mutableStateOf(false) }
    fun label(d: String) = LocalDate.parse(d).let { if (range <= 7) prettyDate(d, "EEE").take(3) else "${it.dayOfMonth}/${it.monthValue}" }
    LazyColumn(contentPadding = PaddingValues(18.dp, 12.dp, 18.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Progreso", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                FilledTonalButton({ addBody = true }) { Icon(Icons.Rounded.MonitorWeight, null); Spacer(Modifier.width(6.dp)); Text("Medidas") }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                listOf(7 to "Semana", 30 to "Mes", 90 to "3 meses").forEachIndexed { i, (d, l) ->
                    SegmentedButton(range == d, { range = d }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(l) }
                }
            }
        }
        val d = data ?: return@LazyColumn
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Peso", d.latest?.let { "${fmt(it)} kg" } ?: "—", Modifier.weight(1f), d.weightChange?.let { (if (it > 0) "+" else "") + fmt(it) + " kg en el período" })
                StatTile("IMC", d.bmi?.let { fmt(it.value) } ?: "—", Modifier.weight(1f), d.bmi?.category)
                StatTile("Entrenos", "${d.workouts}", Modifier.weight(1f), "en ${range} días")
            }
        }
        item {
            AnahiCard {
                Text("Adherencia a metas", style = MaterialTheme.typography.titleMedium)
                for ((k, v) in d.adherence) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(k, Modifier.weight(1f)); Text("$v%", style = MaterialTheme.typography.titleSmall) }
                    LinearProgressIndicator({ v / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item { AnahiCard { Text("Peso", style = MaterialTheme.typography.titleMedium); SeriesChart(d.weight, dc.weight, "kg", "Peso") } }
        item { AnahiCard { Text("Calorías", style = MaterialTheme.typography.titleMedium); SeriesChart(d.days.mapIndexed { i, x -> ChartPoint(label(x), d.kcal[i]) }, dc.kcal, "kcal", "Calorías", bars = true, target = d.targets.kcal.toDouble(), targetLabel = "Meta ${d.targets.kcal}") } }
        item { AnahiCard { Text("Proteína", style = MaterialTheme.typography.titleMedium); SeriesChart(d.days.mapIndexed { i, x -> ChartPoint(label(x), d.protein[i]) }, dc.protein, "g", "Proteína", bars = true, target = d.targets.protein.toDouble(), targetLabel = "Meta ${d.targets.protein} g") } }
        item { AnahiCard { Text("Hidratación", style = MaterialTheme.typography.titleMedium); SeriesChart(d.days.mapIndexed { i, x -> ChartPoint(label(x), d.water[i]) }, dc.water, "ml", "Agua", bars = true, target = d.targets.waterMl.toDouble(), targetLabel = "Meta") } }
        item { AnahiCard { Text("Sueño", style = MaterialTheme.typography.titleMedium); SeriesChart(d.days.mapIndexed { i, x -> ChartPoint(label(x), d.sleep[i]) }, MaterialTheme.colorScheme.tertiary, "h", "Sueño", target = 7.0, targetLabel = "7 h") } }
        item { AnahiCard { Text("Entrenamientos por semana", style = MaterialTheme.typography.titleMedium); SeriesChart(d.weeklyWorkouts, MaterialTheme.colorScheme.primary, "", "Entrenamientos", bars = true) } }
        item { PhotosSection() }
        item {
            SectionHeader("Medidas registradas")
            val list = d.bodies.reversed().take(12)
            if (list.isEmpty()) Muted("Todavía no registraste medidas.")
            for (b in list) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(prettyDate(b.value.date, "d MMM yyyy"), style = MaterialTheme.typography.titleSmall)
                    Muted(listOfNotNull(b.value.weightKg?.let { "${fmt(it)} kg" }, b.value.bodyFatPct?.let { "${fmt(it)}% grasa" }, b.value.waistCm?.let { "cintura ${fmt(it)}" },
                        b.value.hipCm?.let { "cadera ${fmt(it)}" }, b.value.armCm?.let { "brazo ${fmt(it)}" }, b.value.thighCm?.let { "muslo ${fmt(it)}" }).joinToString(" · ") +
                        if (b.value.source == "health_connect") " · Health Connect" else "")
                }
                IconButton({ scope.launch { app.repo.delete(Col.BODY, b.id); toast("Medida eliminada") } }) { Icon(Icons.Rounded.DeleteOutline, "Eliminar") }
            }
        }
    }
    if (addBody) BodyDialog(onDismiss = { addBody = false }) { e ->
        addBody = false
        scope.launch {
            app.repo.put(Col.BODY, BodyEntry.serializer(), e); refresh++
            if (e.weightKg != null) runCatching { app.health.writeWeight(e.weightKg) }
            toast("Medidas guardadas")
        }
    }
}

@Composable
private fun BodyDialog(onDismiss: () -> Unit, onSave: (BodyEntry) -> Unit) {
    val f = remember { mutableStateMapOf<String, String>() }
    fun d(k: String) = f[k]?.toDoubleOrNull()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Registrar medidas") }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScrollCompat()) {
            for ((k, l, u) in listOf(Triple("w", "Peso", "kg"), Triple("bf", "Grasa corporal", "%"), Triple("waist", "Cintura", "cm"), Triple("hip", "Cadera", "cm"),
                Triple("chest", "Pecho", "cm"), Triple("arm", "Brazo", "cm"), Triple("thigh", "Muslo", "cm")))
                NumberField(l, f[k] ?: "", { f[k] = it }, Modifier.fillMaxWidth().padding(vertical = 2.dp), u)
            Muted("Completá solo lo que mediste hoy.", Modifier.padding(top = 6.dp))
        }
    }, confirmButton = {
        Button({ onSave(BodyEntry(today(), d("w"), d("bf"), d("waist"), d("hip"), d("chest"), d("arm"), d("thigh"))) }, enabled = f.values.any { it.toDoubleOrNull() != null }) { Text("Guardar") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
}

@Composable
fun Modifier.verticalScrollCompat(): Modifier = this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

@Composable
private fun PhotosSection() {
    val app = LocalApp.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val toast = LocalSnack.current
    val photos by remember { app.repo.observe(Col.PHOTO, PhotoEntry.serializer()) }.collectAsState(initial = emptyList())
    var compare by remember { mutableStateOf(false) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    suspend fun save(uri: Uri) {
        val b = Images.load(ctx, uri, 1600) ?: run { toast("No se pudo abrir la imagen"); return }
        val name = Images.saveProgressPhoto(ctx, b)
        app.repo.put(Col.PHOTO, PhotoEntry.serializer(), PhotoEntry(today(), name, weightKg = app.repo.latestWeight()?.weightKg))
        toast("Foto guardada (solo en este teléfono)")
    }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> captureUri?.let { u -> if (ok) scope.launch { save(u) } } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { save(u) } }
    AnahiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Fotos de progreso", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton({ captureUri = Images.newCaptureUri(ctx); take.launch(captureUri!!) }) { Icon(Icons.Rounded.PhotoCamera, "Tomar foto") }
            IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Rounded.PhotoLibrary, "Elegir de la galería") }
        }
        val local = photos.filter { Images.photoFile(ctx, it.value.file).exists() }.sortedBy { it.value.date }
        if (local.isEmpty()) Muted("Las fotos quedan solo en el almacenamiento privado de la app: no se suben al servidor ni se incluyen en copias de seguridad en la nube.")
        else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(local.reversed(), key = { it.id }) { p -> PhotoThumb(p.value, Modifier.size(96.dp, 128.dp)) }
            }
            if (local.size >= 2) TextButton({ compare = true }) { Icon(Icons.Rounded.Compare, null); Text(" Comparar primera y última") }
        }
        if (compare && local.size >= 2) Dialog({ compare = false }, DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column {
                    SubTopBarSimple("Comparación") { compare = false }
                    Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (p in listOf(local.first(), local.last())) Column(Modifier.weight(1f)) {
                            PhotoThumb(p.value, Modifier.fillMaxWidth().weight(1f))
                            Text(prettyDate(p.value.date, "d MMM yyyy"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                            p.value.weightKg?.let { Muted("${fmt(it)} kg") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoThumb(p: PhotoEntry, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, p.file) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(Images.photoFile(ctx, p.file).path, BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() }
    }
    Box(modifier.clip(MaterialTheme.shapes.medium)) {
        bmp?.let { Image(it.asImageBitmap(), "Foto del ${p.date}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
