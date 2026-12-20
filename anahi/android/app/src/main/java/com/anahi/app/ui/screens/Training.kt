package com.anahi.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun TrainingScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Text("Entrenamiento", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 6.dp))
        PrimaryScrollableTabRow(tab, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
            listOf("Mi plan", "Ejercicios", "Calendario", "Historial").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        when (tab) { 0 -> PlanTab(); 1 -> LibraryTab(); 2 -> CalendarTab(); else -> HistoryTab() }
    }
}

suspend fun startRoutineDay(app: com.anahi.app.AnahiApp, routineId: String, r: Routine, dayIndex: Int, planId: String? = null): String {
    val hist = app.repo.all(Col.WORKOUT, Workout.serializer()).map { it.value }
    val d = r.days[dayIndex]
    return app.repo.put(Col.WORKOUT, Workout.serializer(), newWorkout(app.catalog, d.name, d.exercises, hist, routineId, dayIndex, planId))
}

@Composable
private fun PlanTab() {
    val app = LocalApp.current; val nav = LocalNav.current; val toast = LocalSnack.current
    val scope = rememberCoroutineScope()
    val routines by remember { app.repo.observe(Col.ROUTINE, Routine.serializer()) }.collectAsState(initial = null)
    val profile by remember { app.repo.profile() }.collectAsState(initial = Profile())
    var confirmGen by remember { mutableStateOf(false) }
    val list = routines ?: return
    val active = list.firstOrNull { it.value.active } ?: list.lastOrNull()
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (active == null) item {
            EmptyState(Icons.Rounded.FitnessCenter, "Todavía no tenés un plan", "Generamos uno según tu objetivo, tu equipo y tus días disponibles.", "Generar plan") { confirmGen = true }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(active.value.name, style = MaterialTheme.typography.titleLarge)
                        Muted("${active.value.days.size} días · " + if (active.value.source == "reglas") "generado por Anahí" else "personalizado")
                    }
                    IconButton({ nav.go(Route.RoutineEdit(active.id)) }) { Icon(Icons.Rounded.Edit, "Editar rutina") }
                }
                if (active.value.notes.isNotBlank()) Muted(active.value.notes)
            }
            items(active.value.days.size) { i ->
                val d = active.value.days[i]
                AnahiCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = MaterialTheme.typography.titleMedium)
                            Muted("${d.exercises.size} ejercicios · ~${d.exercises.sumOf { e -> e.sets * ((if (e.unit == "reps") e.reps * 4 else e.reps) + e.rest) } / 60 + 6} min")
                        }
                        FilledTonalIconButton({ scope.launch { nav.go(Route.Workout(startRoutineDay(app, active.id, active.value, i))) } }) { Icon(Icons.Rounded.PlayArrow, "Empezar ${d.name}") }
                    }
                    Spacer(Modifier.height(8.dp))
                    for (e in d.exercises) {
                        val ex = app.catalog.exById[e.exerciseId]
                        Row(Modifier.fillMaxWidth().clickable { nav.go(Route.Exercise(e.exerciseId)) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            MannequinThumb(ex?.let { app.catalog.motions[it.motion] }, ex?.props.orEmpty(), Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
                            Spacer(Modifier.width(10.dp))
                            Text(ex?.name ?: e.name ?: e.exerciseId, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${e.sets} × ${e.reps}${if (e.unit == "segundos") " s" else ""}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ confirmGen = true }) { Icon(Icons.Rounded.AutoAwesome, null); Spacer(Modifier.width(6.dp)); Text("Nuevo plan") }
                OutlinedButton({
                    scope.launch {
                        val id = app.repo.put(Col.ROUTINE, Routine.serializer(), Routine("Mi rutina", days = listOf(RoutineDay("Día 1")), createdAt = System.currentTimeMillis()))
                        nav.go(Route.RoutineEdit(id))
                    }
                }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Crear rutina") }
            }
        }
        if (list.size > 1) {
            item { SectionHeader("Otras rutinas") }
            items(list.filter { it.id != active?.id }) { r ->
                AnahiCard(onClick = { nav.go(Route.RoutineEdit(r.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(r.value.name, style = MaterialTheme.typography.titleMedium); Muted("${r.value.days.size} días") }
                        TextButton({ scope.launch { app.repo.setActiveRoutine(r.id); toast("Rutina activa: ${r.value.name}") } }) { Text("Activar") }
                    }
                }
            }
        }
    }
    if (confirmGen) {
        var days by remember { mutableIntStateOf(profile.daysPerWeek) }
        var minutes by remember { mutableIntStateOf(profile.minutesPerSession) }
        AlertDialog(
            onDismissRequest = { confirmGen = false },
            title = { Text("Generar plan") },
            text = {
                Column {
                    Muted("Según tu objetivo (${GOALS[profile.goal]?.label?.lowercase()}), equipo y lesiones declaradas.")
                    FieldLabel("Días por semana: $days")
                    Slider(days.toFloat(), { days = it.toInt() }, valueRange = 1f..7f, steps = 5)
                    FieldLabel("Minutos por sesión: $minutes")
                    Slider(minutes.toFloat(), { minutes = (it / 5).toInt() * 5 }, valueRange = 15f..120f, steps = 20)
                    Muted("Se agenda en tu calendario por 4 semanas (reemplaza lo planificado pendiente).")
                }
            },
            confirmButton = {
                Button({
                    confirmGen = false
                    scope.launch {
                        val r = generateRoutine(app.catalog, profile.copy(daysPerWeek = days, minutesPerSession = minutes))
                        for (o in app.repo.all(Col.ROUTINE, Routine.serializer())) if (o.value.active) app.repo.put(Col.ROUTINE, Routine.serializer(), o.value.copy(active = false), o.id)
                        val rid = app.repo.put(Col.ROUTINE, Routine.serializer(), r)
                        val t = today()
                        for (pe in app.repo.all(Col.PLAN, PlanEntry.serializer())) if (pe.value.date >= t && !pe.value.done) app.repo.delete(Col.PLAN, pe.id)
                        for (pe in schedulePlan(rid, r, t, 4, trainingWeekdays(days))) app.repo.put(Col.PLAN, PlanEntry.serializer(), pe)
                        toast("Plan creado y agendado ✓")
                    }
                }) { Text("Generar") }
            },
            dismissButton = { TextButton({ confirmGen = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LibraryTab() {
    val app = LocalApp.current; val nav = LocalNav.current
    val profile by remember { app.repo.profile() }.collectAsState(initial = Profile())
    var q by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var mine by rememberSaveable { mutableStateOf(false) }
    val list = remember(q, group, mine, profile) {
        app.catalog.exercises.filter { e ->
            (group == null || e.group == group) && (!mine || app.catalog.canDo(e, profile.equipment)) &&
                (q.isBlank() || norm(e.name + " " + e.muscles.joinToString(" ")).contains(norm(q)))
        }
    }
    Column {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), placeholder = { Text("Buscar ejercicio o músculo") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge)
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(mine, { mine = !mine }, { Text("Con mi equipo") }, leadingIcon = if (mine) { { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) } } else null) }
            item { FilterChip(group == null, { group = null }, { Text("Todos") }) }
            items(GROUP_NAMES.entries.toList()) { (k, v) -> FilterChip(group == k, { group = if (group == k) null else k }, { Text(v) }) }
        }
        LazyVerticalGrid(GridCells.Adaptive(160.dp), contentPadding = PaddingValues(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { e ->
                Card(onClick = { nav.go(Route.Exercise(e.id)) }, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    MannequinThumb(app.catalog.motions[e.motion], e.props, Modifier.fillMaxWidth().aspectRatio(1.15f))
                    Column(Modifier.padding(10.dp)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(GROUP_NAMES[e.group] + " · " + listOf("", "Principiante", "Intermedio", "Avanzado")[e.level], style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (list.isEmpty()) item { Muted("Sin resultados para esos filtros.") }
        }
    }
}

@Composable
private fun CalendarTab() {
    val app = LocalApp.current; val nav = LocalNav.current; val scope = rememberCoroutineScope(); val toast = LocalSnack.current
    var month by remember { mutableStateOf(YearMonth.now()) }
    var sel by remember { mutableStateOf(today()) }
    val from = month.atDay(1).toString(); val to = month.atEndOfMonth().toString()
    val plans by remember(month) { app.repo.observe(Col.PLAN, PlanEntry.serializer(), from, to) }.collectAsState(initial = emptyList())
    val wos by remember(month) { app.repo.observe(Col.WORKOUT, Workout.serializer(), from, to) }.collectAsState(initial = emptyList())
    val routines by remember { app.repo.observe(Col.ROUTINE, Routine.serializer()) }.collectAsState(initial = emptyList())
    var addOpen by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = month.minusMonths(1) }) { Icon(Icons.Rounded.ChevronLeft, "Mes anterior") }
                Text(prettyDate(month.atDay(1).toString(), "MMMM yyyy"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                IconButton({ month = month.plusMonths(1) }) { Icon(Icons.Rounded.ChevronRight, "Mes siguiente") }
            }
            Row { for (d in listOf("L", "M", "M", "J", "V", "S", "D")) Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val first = month.atDay(1); val offset = first.dayOfWeek.value - 1
            val cells = offset + month.lengthOfMonth()
            for (row in 0 until (cells + 6) / 7) Row {
                for (col in 0 until 7) {
                    val n = row * 7 + col - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (n in 1..month.lengthOfMonth()) {
                            val d = month.atDay(n).toString()
                            val done = wos.any { it.value.date == d && it.value.status == "completado" }
                            val planned = plans.any { it.value.date == d }
                            val isSel = d == sel; val isToday = d == today()
                            Column(
                                Modifier.fillMaxSize().clip(MaterialTheme.shapes.small)
                                    .background(if (isSel) MaterialTheme.colorScheme.primaryContainer else if (isToday) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)
                                    .clickable { sel = d },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Text("$n", fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal)
                                Box(Modifier.size(6.dp).clip(CircleShape).background(when { done -> MaterialTheme.colorScheme.secondary; planned -> MaterialTheme.colorScheme.primary; else -> androidx.compose.ui.graphics.Color.Transparent }))
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)); Text("  Planificado", style = MaterialTheme.typography.labelMedium) }
                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary)); Text("  Completado", style = MaterialTheme.typography.labelMedium) }
            }
        }
        item { SectionHeader(prettyDate(sel), action = "Agendar", onAction = { addOpen = true }) }
        val dayPlans = plans.filter { it.value.date == sel }
        val dayWos = wos.filter { it.value.date == sel }
        if (dayPlans.isEmpty() && dayWos.isEmpty()) item { Muted("Nada agendado. Tocá \"Agendar\" para sumar un entrenamiento.") }
        items(dayPlans) { p ->
            AnahiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(p.value.name, style = MaterialTheme.typography.titleMedium); Muted(if (p.value.done) "Hecho ✓" else "Planificado") }
                    IconButton({ scope.launch { app.repo.delete(Col.PLAN, p.id); toast("Quitado del calendario") } }) { Icon(Icons.Rounded.DeleteOutline, "Quitar") }
                    val r = routines.firstOrNull { it.id == p.value.routineId }
                    if (!p.value.done && r != null && p.value.dayIndex < r.value.days.size)
                        FilledTonalIconButton({ scope.launch { nav.go(Route.Workout(startRoutineDay(app, r.id, r.value, p.value.dayIndex, p.id))) } }) { Icon(Icons.Rounded.PlayArrow, "Empezar") }
                }
            }
        }
        items(dayWos) { w -> WorkoutSummaryCard(w) }
    }
    if (addOpen) {
        var weekly by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { addOpen = false }, title = { Text("Agendar el ${prettyDate(sel, "d 'de' MMMM")}") }, text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(weekly, { weekly = it }); Text("Repetir cada semana (8 semanas)") }
                for (r in routines) for ((i, d) in r.value.days.withIndex()) {
                    TextButton({
                        addOpen = false
                        scope.launch {
                            val n = if (weekly) 8 else 1
                            for (k in 0 until n) app.repo.put(Col.PLAN, PlanEntry.serializer(), PlanEntry(sel.plusDays(7L * k), r.id, i, d.name))
                            toast(if (weekly) "Agendado por 8 semanas" else "Agendado")
                        }
                    }) { Text("${r.value.name} — ${d.name}", textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth()) }
                }
                if (routines.isEmpty()) Muted("Primero creá o generá una rutina.")
            }
        }, confirmButton = { TextButton({ addOpen = false }) { Text("Cerrar") } })
    }
}

@Composable
fun WorkoutSummaryCard(w: Rec<Workout>) {
    val nav = LocalNav.current
    AnahiCard(onClick = { nav.go(Route.Workout(w.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (w.value.status == "completado") Icons.Rounded.CheckCircle else Icons.Rounded.PauseCircle, null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(w.value.name, style = MaterialTheme.typography.titleMedium)
                Muted("${prettyDate(w.value.date, "EEE d MMM")} · ${w.value.durationSec / 60} min · ${doneSets(w.value)} series · ${volume(w.value).toInt()} kg de volumen")
            }
        }
    }
}

@Composable
private fun HistoryTab() {
    val app = LocalApp.current
    val wos by remember { app.repo.observe(Col.WORKOUT, Workout.serializer()) }.collectAsState(initial = emptyList())
    val list = wos.sortedByDescending { it.value.date + it.value.startedAt }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (list.isEmpty()) item { EmptyState(Icons.Rounded.History, "Sin entrenamientos aún", "Cuando completes una sesión, vas a ver acá tu historial y tu volumen.") }
        else item {
            val last30 = list.filter { it.value.status == "completado" && it.value.date >= today().plusDays(-29) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Últimos 30 días", "${last30.size}", Modifier.weight(1f), "entrenamientos")
                StatTile("Minutos", "${last30.sumOf { it.value.durationSec } / 60}", Modifier.weight(1f))
                StatTile("Volumen", "${(last30.sumOf { volume(it.value) } / 1000).let { fmt(Math.round(it * 10) / 10.0) }} t", Modifier.weight(1f))
            }
        }
        items(list, key = { it.id }) { WorkoutSummaryCard(it) }
    }
}
