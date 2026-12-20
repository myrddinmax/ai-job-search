package com.anahi.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.media.*
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import com.anahi.app.ui.theme.LocalDataColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.time.LocalTime

val MEALS = linkedMapOf("desayuno" to "Desayuno", "almuerzo" to "Almuerzo", "merienda" to "Merienda", "cena" to "Cena", "snack" to "Colación")
fun defaultMeal(): String = when (LocalTime.now().hour) { in 5..10 -> "desayuno"; in 11..14 -> "almuerzo"; in 15..18 -> "merienda"; in 19..23 -> "cena"; else -> "snack" }
val SOURCE_NAMES = mapOf("base" to "Base de alimentos", "foto_ia" to "Foto (IA)", "texto_ia" to "Descripción (IA)", "codigo" to "Código de barras", "etiqueta" to "Etiqueta", "manual" to "Manual", "voz" to "Voz")

private enum class Mode { None, Search, Text, Barcode }

@Composable
fun NutritionScreen() {
    val app = LocalApp.current; val toast = LocalSnack.current; val ctx = LocalContext.current
    val scope = rememberCoroutineScope(); val dc = LocalDataColors.current
    var date by remember { mutableStateOf(today()) }
    val day by remember(date) { observeDay(app.repo, date) }.collectAsState(initial = null)
    var mode by remember { mutableStateOf(Mode.None) }
    var sheet by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<List<FoodItem>?>(null) }
    var reviewNote by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Rec<FoodEntry>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var meal by remember { mutableStateOf(defaultMeal()) }
    var aiOk by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { aiOk = app.remote.aiAvailable() }
    val recents by produceState(emptyList<FoodEntry>(), sheet) {
        value = app.repo.range(Col.FOOD, FoodEntry.serializer(), today().plusDays(-30), today()).map { it.value }.reversed().distinctBy { norm(it.name) }.take(8)
    }

    // ---- foto (IA)
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    var captureFor by remember { mutableStateOf("foto") }
    suspend fun handleImage(uri: Uri) {
        if (captureFor == "etiqueta") {
            busy = "Leyendo la etiqueta…"
            val text = recognizeText(ctx, uri)
            val label = parseNutritionLabel(text)
            busy = null
            if (label == null) { toast("No pude leer la tabla nutricional. Probá con mejor luz o cargala a mano."); return }
            val g = label.portionGrams ?: 100.0
            reviewNote = "Valores leídos de la etiqueta (por 100 g: ${label.per100.kcal.toInt()} kcal). Revisalos: el OCR puede confundir dígitos."
            review = listOf(fromPer100(label.name, label.per100, g, "etiqueta", estimated = false))
            return
        }
        if (!aiOk) { toast("El análisis de fotos requiere conectar tu cuenta a un servidor con IA (Ajustes)."); return }
        busy = "Analizando la foto…"
        try {
            val bmp = Images.load(ctx, uri, 1024) ?: throw IllegalStateException("No se pudo abrir la imagen")
            val r = app.remote.foodPhoto(Images.toDataUrl(bmp))
            reviewNote = (if (r.notes.isNotBlank()) r.notes + " " else "") + "Las cantidades son estimaciones: ajustalas antes de guardar."
            review = r.items.ifEmpty { toast("No identifiqué alimentos en la foto."); null }
        } catch (e: Exception) { toast("No se pudo analizar: ${e.message}") } finally { busy = null }
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = captureUri; if (ok && u != null) scope.launch { handleImage(u) } }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { handleImage(u) } }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast("Necesito permiso de cámara") else if (captureFor == "codigo") mode = Mode.Barcode else { captureUri = Images.newCaptureUri(ctx); takePicture.launch(captureUri!!) }
    }
    fun withCamera(kind: String) {
        captureFor = kind; sheet = false
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (kind == "codigo") mode = Mode.Barcode else { captureUri = Images.newCaptureUri(ctx); takePicture.launch(captureUri!!) }
        } else camPerm.launch(Manifest.permission.CAMERA)
    }

    // ---- código de barras
    fun lookupBarcode(code: String) {
        mode = Mode.None
        scope.launch {
            busy = "Buscando el producto $code…"
            try {
                val p = app.api.openFoodFacts(code)
                if (p == null) { toast("Producto no encontrado en Open Food Facts. Podés leer la etiqueta o cargarlo a mano."); return@launch }
                val n = p["nutriments"]?.jsonObject ?: JsonObject(emptyMap())
                fun v(k: String) = n[k]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val kcal = n["energy-kcal_100g"]?.jsonPrimitive?.doubleOrNull ?: (v("energy_100g") / 4.184)
                val name = listOfNotNull(p["product_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }, p["brands"]?.jsonPrimitive?.contentOrNull?.split(',')?.firstOrNull()).joinToString(" · ").ifBlank { "Producto $code" }
                val grams = p["serving_quantity"]?.jsonPrimitive?.doubleOrNull ?: 100.0
                reviewNote = "Datos de Open Food Facts (por 100 g). Ajustá la cantidad que consumiste."
                review = listOf(fromPer100(name, Per100(kcal, v("proteins_100g"), v("carbohydrates_100g"), v("fat_100g"), v("fiber_100g")), grams, "codigo", estimated = false, barcode = code))
            } catch (e: Exception) { toast("Sin conexión para buscar el código: ${e.message}") } finally { busy = null }
        }
    }

    // ---- voz
    var textInput by remember { mutableStateOf("") }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { textInput = it; mode = Mode.Text }
    }
    fun analyzeText() {
        val t = textInput.trim(); if (t.isEmpty()) return
        mode = Mode.None
        scope.launch {
            busy = "Interpretando…"
            try {
                if (aiOk) {
                    val r = app.remote.foodText(t)
                    reviewNote = (r.notes.ifBlank { "" } + " Valores estimados: revisalos.").trim()
                    review = r.items
                } else {
                    val (items, unknown) = parseFoodText(t, app.catalog)
                    reviewNote = "Interpretado con la base local." + if (unknown.isNotEmpty()) " No reconocí: ${unknown.joinToString()}." else ""
                    review = items
                }
                if (review.isNullOrEmpty()) { toast("No reconocí alimentos. Probá con \"2 huevos y 150 g de arroz\"."); review = null }
            } catch (e: Exception) {
                val (items, _) = parseFoodText(t, app.catalog); review = items.ifEmpty { null }; reviewNote = "Sin conexión: interpretado con la base local."
            } finally { busy = null }
        }
    }

    val s = day
    LazyColumn(contentPadding = PaddingValues(18.dp, 12.dp, 18.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Nutrición", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton({ date = date.plusDays(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Día anterior") }
                TextButton({ date = today() }) { Text(if (date == today()) "Hoy" else prettyDate(date, "EEE d MMM")) }
                IconButton({ date = date.plusDays(1) }, enabled = date < today()) { Icon(Icons.Rounded.ChevronRight, "Día siguiente") }
            }
        }
        if (s != null) item {
            AnahiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing((s.consumed.kcal / s.targets.kcal).toFloat(), 104.dp, 10.dp, dc.kcal) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${s.consumed.kcal.toInt()}", style = MaterialTheme.typography.headlineSmall)
                            Text("de ${s.targets.kcal} kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        MacroBar("Proteína", s.consumed.protein, s.targets.protein, dc.protein)
                        MacroBar("Carbohidratos", s.consumed.carbs, s.targets.carbs, dc.carbs)
                        MacroBar("Grasas", s.consumed.fat, s.targets.fat, dc.fat)
                    }
                }
                Muted("Fibra ${s.consumed.fiber.toInt()} / ${s.targets.fiber} g" + if (s.estimatedShare > 0) " · ${s.estimatedShare}% de los registros son estimados" else " · datos registrados")
            }
        }
        if (s != null) item {
            AnahiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WaterDrop, null, tint = dc.water)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) { Text("Agua", style = MaterialTheme.typography.titleMedium); Muted("${s.consumed.waterMl.toInt()} / ${s.targets.waterMl} ml") }
                    for (ml in listOf(200, 350, 500)) TextButton({ scope.launch { app.repo.addWater(ml.toDouble(), date) } }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("+$ml") }
                }
                LinearProgressIndicator({ (s.consumed.waterMl / s.targets.waterMl).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), color = dc.water)
                s.water.lastOrNull()?.let { last -> TextButton({ scope.launch { app.repo.delete(Col.WATER, last.id); toast("Se quitó el último registro de agua") } }) { Text("Deshacer último (${last.value.ml.toInt()} ml)") } }
            }
        }
        if (s != null) for ((mk, mn) in MEALS) {
            val list = s.foods.filter { it.value.meal == mk }
            if (list.isEmpty()) continue
            item(key = mk) {
                AnahiCard {
                    Row { Text(mn, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); Muted("${list.sumOf { it.value.kcal }.toInt()} kcal") }
                    for (f in list) Row(Modifier.fillMaxWidth().clickable { editing = f }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.value.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Muted("${f.value.grams?.let { "${it.toInt()} g · " } ?: ""}P ${f.value.protein.toInt()} · C ${f.value.carbs.toInt()} · G ${f.value.fat.toInt()}" +
                                " · ${SOURCE_NAMES[f.value.source] ?: f.value.source}", maxLines = 1)
                        }
                        if (f.value.estimated) Pill("estimado", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                        Text("  ${f.value.kcal.toInt()}", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (s != null && s.foods.isEmpty()) item { EmptyState(Icons.Rounded.Restaurant, "Sin comidas registradas", "Sacá una foto, escaneá un código, dictá lo que comiste o buscá en la base.") }
    }
    Box(Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.BottomEnd) {
        ExtendedFloatingActionButton(onClick = { sheet = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Registrar comida") })
    }

    if (sheet) AddFoodSheet(
        onDismiss = { sheet = false }, aiOk = aiOk,
        onMethod = { m ->
            when (m) {
                "foto" -> withCamera("foto")
                "galeria" -> { captureFor = "foto"; sheet = false; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                "codigo" -> withCamera("codigo")
                "etiqueta" -> withCamera("etiqueta")
                "texto" -> { sheet = false; mode = Mode.Text }
                "voz" -> { sheet = false; runCatching { voice.launch(speechIntent("¿Qué comiste?")) }.onFailure { toast("El reconocimiento de voz no está disponible") } }
                "buscar" -> { sheet = false; mode = Mode.Search }
                "manual" -> { sheet = false; reviewNote = "Carga manual."; review = listOf(FoodItem("", 100.0, 0.0, 0.0, 0.0, 0.0, estimated = false, source = "manual")) }
            }
        },
        recents = recents,
        onRecent = { f ->
            sheet = false; reviewNote = "Repetido de un registro anterior."
            review = listOf(FoodItem(f.name, f.grams ?: 100.0, f.kcal, f.protein, f.carbs, f.fat, f.fiber, f.estimated, f.source, barcode = f.barcode, foodId = f.foodId))
        },
    )
    when (mode) {
        Mode.Search -> FoodSearchDialog(onDismiss = { mode = Mode.None }) { f ->
            mode = Mode.None; reviewNote = "Valores de la base de alimentos (aproximados)."
            review = listOf(fromPer100(f.name, f.per100, f.portion.grams, "base", foodId = f.id))
        }
        Mode.Text -> AlertDialog(onDismissRequest = { mode = Mode.None }, title = { Text("¿Qué comiste?") }, text = {
            Column {
                OutlinedTextField(textInput, { textInput = it }, Modifier.fillMaxWidth(), placeholder = { Text("Ej.: 2 huevos, 150 g de arroz y una banana") }, minLines = 3)
                Muted(if (aiOk) "Lo interpreta la IA (estimación)." else "Se interpreta con la base local de ${app.catalog.foods.size} alimentos.", Modifier.padding(top = 6.dp))
            }
        }, confirmButton = { Button({ analyzeText() }, enabled = textInput.isNotBlank()) { Text("Interpretar") } },
            dismissButton = { TextButton({ runCatching { voice.launch(speechIntent("¿Qué comiste?")) } }) { Icon(Icons.Rounded.Mic, null); Text(" Dictar") } })
        Mode.Barcode -> Dialog({ mode = Mode.None }, DialogProperties(usePlatformDefaultWidth = false)) {
            var manual by remember { mutableStateOf("") }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column {
                    SubTopBarSimple("Escanear código") { mode = Mode.None }
                    BarcodeScannerView(Modifier.fillMaxWidth().weight(1f)) { code -> lookupBarcode(code) }
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        NumberField("O ingresá el código", manual, { manual = it }, Modifier.weight(1f), decimal = false)
                        Spacer(Modifier.width(8.dp))
                        Button({ lookupBarcode(manual) }, enabled = manual.length >= 8) { Text("Buscar") }
                    }
                }
            }
        }
        Mode.None -> {}
    }
    review?.let { items ->
        ReviewDialog(items, reviewNote, meal, onMeal = { meal = it }, onDismiss = { review = null }) { final ->
            review = null
            scope.launch {
                val t = nowTime()
                for (it in final) app.repo.addFood(it.toEntry(date, meal, t))
                toast("Registrado: ${final.sumOf { it.kcal }.toInt()} kcal en ${MEALS[meal]?.lowercase()}")
            }
        }
    }
    editing?.let { rec ->
        val fe = rec.value
        ReviewDialog(listOf(FoodItem(fe.name, fe.grams ?: 100.0, fe.kcal, fe.protein, fe.carbs, fe.fat, fe.fiber, fe.estimated, fe.source, barcode = fe.barcode, foodId = fe.foodId)),
            if (fe.estimated) "Registro estimado." else "Registro verificado.", fe.meal, onMeal = { m -> editing = rec.copy(value = fe.copy(meal = m)) }, onDismiss = { editing = null },
            onDelete = { scope.launch { app.repo.delete(Col.FOOD, rec.id); editing = null; toast("Eliminado") } },
        ) { final ->
            val i = final.first()
            scope.launch { app.repo.put(Col.FOOD, FoodEntry.serializer(), fe.copy(name = i.name, grams = i.grams, kcal = i.kcal, protein = i.protein, carbs = i.carbs, fat = i.fat, fiber = i.fiber), rec.id); editing = null; toast("Actualizado") }
        }
    }
    busy?.let { msg -> Dialog({}) { Surface(shape = MaterialTheme.shapes.large) { Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Spacer(Modifier.width(16.dp)); Text(msg) } } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubTopBarSimple(title: String, onClose: () -> Unit) {
    TopAppBar(title = { Text(title) }, navigationIcon = { IconButton(onClose) { Icon(Icons.Rounded.Close, "Cerrar") } })
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddFoodSheet(onDismiss: () -> Unit, aiOk: Boolean, onMethod: (String) -> Unit, recents: List<FoodEntry>, onRecent: (FoodEntry) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Registrar comida", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            val methods = listOf(
                Triple("foto", "Foto", Icons.Rounded.PhotoCamera), Triple("galeria", "Galería", Icons.Rounded.PhotoLibrary),
                Triple("codigo", "Código de barras", Icons.Rounded.QrCodeScanner), Triple("etiqueta", "Etiqueta", Icons.Rounded.DocumentScanner),
                Triple("voz", "Voz", Icons.Rounded.Mic), Triple("texto", "Describir", Icons.Rounded.EditNote),
                Triple("buscar", "Buscar", Icons.Rounded.Search), Triple("manual", "Manual", Icons.Rounded.Calculate),
            )
            FlowRow(maxItemsInEachRow = 4, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, l, i) in methods) MethodTile(l, i, Modifier.weight(1f)) { onMethod(k) }
            }
            if (recents.isNotEmpty()) {
                FieldLabel("Recientes")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in recents) AssistChip({ onRecent(f) }, { Text("${f.name.take(28)} · ${f.kcal.toInt()} kcal", maxLines = 1) })
                }
            }
            Spacer(Modifier.height(10.dp))
            Muted(if (aiOk) "La foto y la descripción se analizan con IA: los valores son estimaciones que podés corregir." else "Foto con IA: conectá tu cuenta a un servidor con IA en Ajustes. Código, etiqueta, voz y búsqueda funcionan igual.")
        }
    }
}

@Composable
private fun MethodTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun FoodSearchDialog(onDismiss: () -> Unit, onPick: (Food) -> Unit) {
    val app = LocalApp.current
    var q by remember { mutableStateOf("") }
    val res = remember(q) { if (q.isBlank()) app.catalog.foods.filter { it.paraguay }.take(12) else app.catalog.searchFoods(q, 25) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Buscar alimento") }, text = {
        Column {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Ej.: chipa, arroz, pollo") }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) })
            if (q.isBlank()) Muted("Sugerencias de comida paraguaya:", Modifier.padding(top = 8.dp))
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(res, key = { it.id }) { f ->
                    ListItem(headlineContent = { Text(f.name) }, supportingContent = { Text("${f.portion.name} (${f.portion.grams.toInt()} g) · ${(f.per100.kcal * f.portion.grams / 100).toInt()} kcal") },
                        modifier = Modifier.clickable { onPick(f) })
                }
                if (res.isEmpty()) item { Muted("Sin resultados. Probá \"Describir\" o la carga manual.") }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text("Cerrar") } })
}

/** Revisión antes de guardar: el usuario corrige nombre, cantidad y valores. */
@Composable
fun ReviewDialog(initial: List<FoodItem>, note: String, meal: String, onMeal: (String) -> Unit, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (List<FoodItem>) -> Unit) {
    var items by remember(initial) { mutableStateOf(initial) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                SubTopBarSimple("Revisar y guardar", onDismiss)
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        if (note.isNotBlank()) AnahiCard(container = MaterialTheme.colorScheme.tertiaryContainer) { Text(note, color = MaterialTheme.colorScheme.onTertiaryContainer) }
                        FieldLabel("Comida")
                        ChoiceChips(MEALS, meal, onMeal)
                    }
                    itemsIndexed(items) { i, it -> FoodItemEditor(it, onChange = { n -> items = items.mapIndexed { j, x -> if (j == i) n else x } }, onRemove = if (items.size > 1) { { items = items.filterIndexed { j, _ -> j != i } } } else null) }
                    item {
                        val k = items.sumOf { it.kcal }
                        Text("Total: ${k.toInt()} kcal · P ${items.sumOf { it.protein }.toInt()} g · C ${items.sumOf { it.carbs }.toInt()} g · G ${items.sumOf { it.fat }.toInt()} g", style = MaterialTheme.typography.titleMedium)
                    }
                }
                Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onDelete != null) OutlinedButton(onDelete, Modifier.weight(1f)) { Text("Eliminar") }
                    Button({ onSave(items) }, Modifier.weight(1f), enabled = items.all { it.name.isNotBlank() }) { Text("Guardar") }
                }
            }
        }
    }
}

@Composable
private fun FoodItemEditor(it: FoodItem, onChange: (FoodItem) -> Unit, onRemove: (() -> Unit)?) {
    var grams by remember(it.name) { mutableStateOf(fmt(it.grams)) }
    var adv by remember { mutableStateOf(it.source == "manual") }
    AnahiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(it.name, { v -> onChange(it.copy(name = v)) }, Modifier.weight(1f), label = { Text("Alimento") }, singleLine = true)
            if (onRemove != null) IconButton(onRemove) { Icon(Icons.Rounded.Close, "Quitar") }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            NumberField("Cantidad", grams, { v -> grams = v; v.toDoubleOrNull()?.let { g -> onChange(it.scaledTo(g)) } }, Modifier.width(140.dp), "g")
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${it.kcal.toInt()} kcal", style = MaterialTheme.typography.titleMedium)
                Text("P ${fmt(it.protein)} · C ${fmt(it.carbs)} · G ${fmt(it.fat)} g", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (it.estimated) Pill("estimado" + (it.confidence?.let { c -> " · confianza $c" } ?: ""), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    else Pill("verificado")
                }
            }
        }
        TextButton({ adv = !adv }) { Text(if (adv) "Ocultar valores" else "Corregir valores") }
        if (adv) {
            var k by remember { mutableStateOf(fmt(it.kcal)) }; var p by remember { mutableStateOf(fmt(it.protein)) }
            var c by remember { mutableStateOf(fmt(it.carbs)) }; var f by remember { mutableStateOf(fmt(it.fat)) }; var fi by remember { mutableStateOf(fmt(it.fiber)) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField("kcal", k, { v -> k = v; onChange(it.copy(kcal = v.toDoubleOrNull() ?: 0.0)) }, Modifier.weight(1f))
                NumberField("Prot.", p, { v -> p = v; onChange(it.copy(protein = v.toDoubleOrNull() ?: 0.0)) }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField("Carb.", c, { v -> c = v; onChange(it.copy(carbs = v.toDoubleOrNull() ?: 0.0)) }, Modifier.weight(1f))
                NumberField("Grasa", f, { v -> f = v; onChange(it.copy(fat = v.toDoubleOrNull() ?: 0.0)) }, Modifier.weight(1f))
                NumberField("Fibra", fi, { v -> fi = v; onChange(it.copy(fiber = v.toDoubleOrNull() ?: 0.0)) }, Modifier.weight(1f))
            }
        }
    }
}
