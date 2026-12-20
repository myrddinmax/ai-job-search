package com.anahi.app.ui.screens

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun elapsedSec(w: Workout, now: Long) = w.durationSec + if (w.status == "en_curso") (now - w.startedAt) / 1000 else 0

@Composable
fun WorkoutScreen(id: String) {
    val app = LocalApp.current; val nav = LocalNav.current; val toast = LocalSnack.current
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val stored by remember(id) { app.repo.observeOne(Col.WORKOUT, Workout.serializer(), id) }.collectAsState(initial = null)
    var w by remember { mutableStateOf<Workout?>(null) }
    LaunchedEffect(stored) { if (w == null && stored != null) w = stored!!.value }
    // Guardado automático (debounce)
    LaunchedEffect(w) { val cur = w ?: return@LaunchedEffect; delay(500); if (cur != stored?.value) app.repo.put(Col.WORKOUT, Workout.serializer(), cur, id) }
    val wk = w ?: run { Column { SubTopBar("Entrenamiento") }; return }
    val profile by remember { app.repo.profile() }.collectAsState(initial = Profile())

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    var restEnd by remember { mutableLongStateOf(0L) }
    var restTotal by remember { mutableIntStateOf(0) }
    val restLeft = ((restEnd - now) / 1000).coerceAtLeast(0)
    LaunchedEffect(restEnd) {
        if (restEnd == 0L) return@LaunchedEffect
        delay((restEnd - System.currentTimeMillis()).coerceAtLeast(0))
        if (restEnd != 0L) { alertRestDone(ctx); restEnd = 0L }
    }
    var swapFor by remember { mutableStateOf<Int?>(null) }
    var finishOpen by remember { mutableStateOf(false) }
    val done = wk.status == "completado"
    val idx = wk.currentIndex.coerceIn(0, (wk.exercises.size - 1).coerceAtLeast(0))

    fun update(f: (Workout) -> Workout) { w = f(wk) }
    fun updateEx(i: Int, f: (WorkoutExercise) -> WorkoutExercise) = update { it.copy(exercises = it.exercises.mapIndexed { j, e -> if (j == i) f(e) else e }) }

    Column(Modifier.fillMaxSize()) {
        SubTopBar(wk.name) {
            if (!done) IconButton({
                val t = System.currentTimeMillis()
                update { if (it.status == "en_curso") it.copy(status = "pausado", durationSec = elapsedSec(it, t)) else it.copy(status = "en_curso", startedAt = t) }
                restEnd = 0L
            }) { Icon(if (wk.status == "en_curso") Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (wk.status == "en_curso") "Pausar" else "Reanudar") }
        }
        // Cabecera con tiempo y progreso
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val e = elapsedSec(wk, now)
            Text("%d:%02d".format(e / 60, e % 60), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(10.dp))
            Pill(when (wk.status) { "pausado" -> "En pausa"; "completado" -> "Completado"; else -> "En curso" })
            Spacer(Modifier.weight(1f))
            val total = wk.exercises.sumOf { it.sets.size }; val ds = doneSets(wk)
            Muted("$ds/$total series")
        }
        LinearProgressIndicator({ if (wk.exercises.isEmpty()) 0f else doneSets(wk).toFloat() / wk.exercises.sumOf { it.sets.size }.coerceAtLeast(1) }, Modifier.fillMaxWidth().padding(18.dp, 8.dp))
        // Selector de ejercicios
        LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(wk.exercises) { i, e ->
                val complete = e.sets.isNotEmpty() && e.sets.all { it.done }
                FilterChip(i == idx, { update { it.copy(currentIndex = i) } }, { Text("${i + 1}. ${(app.catalog.exById[e.exerciseId ?: ""]?.name ?: e.name ?: "").take(18)}") },
                    leadingIcon = if (complete) { { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) } } else null)
            }
        }
        // Temporizador de descanso
        AnimatedVisibility(restEnd != 0L) {
            Row(Modifier.fillMaxWidth().padding(18.dp, 8.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.secondaryContainer).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(if (restTotal > 0) restLeft / restTotal.toFloat() else 0f, 52.dp, 6.dp, MaterialTheme.colorScheme.secondary) { Text("$restLeft", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text("Descanso", style = MaterialTheme.typography.titleMedium); Muted("Respirá profundo y prepará la siguiente serie.") }
                TextButton({ restEnd += 15_000; restTotal += 15 }) { Text("+15 s") }
                TextButton({ restEnd = 0L }) { Text("Saltar") }
            }
        }
        val e = wk.exercises.getOrNull(idx)
        if (e == null) { EmptyState(Icons.Rounded.FitnessCenter, "Sesión vacía", "Esta sesión no tiene ejercicios."); return@Column }
        val ex = app.catalog.exById[e.exerciseId ?: ""]
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MannequinThumb(ex?.let { app.catalog.motions[it.motion] }, ex?.props.orEmpty(), Modifier.size(84.dp).clip(MaterialTheme.shapes.medium))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ex?.name ?: e.name ?: "Ejercicio", style = MaterialTheme.typography.titleLarge)
                        Muted("Objetivo: ${e.sets.size} × ${e.targetReps} ${if (e.unit == "segundos") "s" else "reps"} · descanso ${e.rest} s")
                        Row {
                            TextButton({ ex?.let { nav.go(Route.Exercise(it.id)) } }, contentPadding = PaddingValues(0.dp)) { Text("Ver técnica") }
                            Spacer(Modifier.width(12.dp))
                            if (!done) TextButton({ swapFor = idx }, contentPadding = PaddingValues(0.dp)) { Text("Cambiar") }
                        }
                    }
                }
                e.note?.let { Muted("📈 $it") }
                ex?.cues?.firstOrNull()?.let { Muted("💡 $it") }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Text("Serie", Modifier.width(48.dp), style = MaterialTheme.typography.labelMedium)
                    Text("kg", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    Text(if (e.unit == "segundos") "seg" else "reps", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.width(56.dp))
                }
            }
            itemsIndexed(e.sets) { si, set ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(if (set.done) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${si + 1}", Modifier.width(42.dp).padding(start = 8.dp), fontWeight = FontWeight.Bold)
                    Stepper(set.weightKg, if (ex?.equipment?.any { it.contains("barra") } == true) 2.5 else 1.0, Modifier.weight(1f), enabled = !done) { v -> updateEx(idx) { it.copy(sets = it.sets.mapIndexed { k, s -> if (k == si) s.copy(weightKg = v) else s }) } }
                    Stepper(set.reps, 1.0, Modifier.weight(1f), enabled = !done) { v -> updateEx(idx) { it.copy(sets = it.sets.mapIndexed { k, s -> if (k == si) s.copy(reps = v) else s }) } }
                    IconToggleButton(set.done, { checked ->
                        if (done) return@IconToggleButton
                        if (wk.status == "pausado") update { it.copy(status = "en_curso", startedAt = System.currentTimeMillis()) }
                        updateEx(idx) { it.copy(sets = it.sets.mapIndexed { k, s -> if (k == si) s.copy(done = checked) else s }) }
                        if (checked) { restTotal = e.rest; restEnd = System.currentTimeMillis() + e.rest * 1000L }
                        if (checked && e.sets.count { it.done } + 1 == e.sets.size && idx < wk.exercises.lastIndex) toast("¡Ejercicio completo! Seguimos con el próximo cuando termines el descanso.")
                    }) { Icon(if (set.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, "Serie ${si + 1} hecha", tint = if (set.done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline) }
                }
            }
            if (!done) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ updateEx(idx) { it.copy(sets = it.sets + (it.sets.lastOrNull()?.copy(done = false) ?: WorkoutSet(it.targetReps.toDouble()))) } }) { Icon(Icons.Rounded.Add, null); Text(" Serie") }
                    if (e.sets.size > 1) TextButton({ updateEx(idx) { it.copy(sets = it.sets.dropLast(1)) } }) { Icon(Icons.Rounded.Remove, null); Text(" Serie") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton({ update { it.copy(currentIndex = idx - 1) } }, enabled = idx > 0, modifier = Modifier.weight(1f)) { Text("Anterior") }
                    if (idx < wk.exercises.lastIndex) Button({ update { it.copy(currentIndex = idx + 1) } }, Modifier.weight(1f)) { Text("Siguiente") }
                    else if (!done) Button({ finishOpen = true }, Modifier.weight(1f)) { Text("Finalizar") }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
    swapFor?.let { i ->
        val cur = wk.exercises[i]
        val alts = remember(cur.exerciseId) { alternativesFor(app.catalog, cur.exerciseId ?: "", profile.equipment) }
        AlertDialog(onDismissRequest = { swapFor = null }, title = { Text("Cambiar ejercicio") }, text = {
            LazyColumn {
                itemsIndexed(alts) { _, a ->
                    val ok = app.catalog.canDo(a, profile.equipment)
                    ListItem(
                        headlineContent = { Text(a.name) },
                        supportingContent = { Text((if (a.equipment.isEmpty()) "Peso corporal" else a.equipment.joinToString { q -> q.split('|').joinToString(" o ") { EQUIPMENT_NAMES[it] ?: it } }) + if (!ok) " · no tenés este equipo" else "") },
                        leadingContent = { MannequinThumb(app.catalog.motions[a.motion], a.props, Modifier.size(44.dp).clip(MaterialTheme.shapes.small)) },
                        modifier = Modifier.clip(MaterialTheme.shapes.medium).let { m -> m },
                        trailingContent = { TextButton({
                            val hist = emptyList<Workout>()
                            val re = RoutineExercise(a.id, a.name, cur.sets.size, cur.targetReps, cur.rest, if (a.kind == "time") "segundos" else "reps")
                            scope.launch {
                                val h = app.repo.all(Col.WORKOUT, Workout.serializer()).map { it.value }
                                val nw = prefillExercises(app.catalog, listOf(re), h.ifEmpty { hist }).first()
                                updateEx(i) { nw }
                                swapFor = null; toast("Cambiado por ${a.name}")
                            }
                        }) { Text("Usar") } },
                    )
                }
            }
        }, confirmButton = { TextButton({ swapFor = null }) { Text("Cancelar") } })
    }
    if (finishOpen) AlertDialog(onDismissRequest = { finishOpen = false }, title = { Text("¿Finalizar entrenamiento?") }, text = {
        val pending = wk.exercises.sumOf { it.sets.count { s -> !s.done } }
        Text(if (pending > 0) "Quedan $pending series sin marcar. Se guardan solo las series hechas." else "¡Completaste todas las series! 🌸")
    }, confirmButton = {
        Button({
            finishOpen = false
            val t = System.currentTimeMillis()
            val fin = wk.copy(status = "completado", durationSec = elapsedSec(wk, t), endedAt = t)
            w = fin
            scope.launch {
                app.repo.put(Col.WORKOUT, Workout.serializer(), fin, id)
                fin.planId?.let { pid -> app.repo.get(Col.PLAN, PlanEntry.serializer(), pid)?.let { app.repo.put(Col.PLAN, PlanEntry.serializer(), it.value.copy(done = true), pid) } }
                toast("¡Entrenamiento guardado! ${fin.durationSec / 60} min · ${volume(fin).toInt()} kg de volumen")
                nav.back()
            }
        }) { Text("Finalizar") }
    }, dismissButton = { TextButton({ finishOpen = false }) { Text("Seguir") } })
}

@Composable
fun Stepper(value: Double, step: Double, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Double) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        IconButton({ onChange((value - step).coerceAtLeast(0.0)) }, enabled = enabled, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Remove, "Menos", Modifier.size(18.dp)) }
        Text(fmt(value), Modifier.widthIn(min = 36.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        IconButton({ onChange(value + step) }, enabled = enabled, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Add, "Más", Modifier.size(18.dp)) }
    }
}

private fun alertRestDone(ctx: Context) {
    runCatching {
        val v = ctx.getSystemService(Vibrator::class.java)
        v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180), -1))
    }
    runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70).startTone(ToneGenerator.TONE_PROP_BEEP2, 300) }
}
