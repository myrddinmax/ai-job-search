package com.anahi.app.ui.screens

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import com.anahi.app.ui.theme.LocalDataColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val ES = Locale.forLanguageTag("es-419")
fun prettyDate(d: String, pattern: String = "EEEE d 'de' MMMM"): String =
    LocalDate.parse(d).format(DateTimeFormatter.ofPattern(pattern, ES)).replaceFirstChar { it.uppercase() }

@Composable
fun HomeScreen() {
    val app = LocalApp.current; val nav = LocalNav.current; val toast = LocalSnack.current; val st = LocalSettings.current
    val scope = rememberCoroutineScope()
    val date = remember { today() }
    val day by remember { observeDay(app.repo, date) }.collectAsState(initial = null)
    val inProgress by remember { app.repo.observe(Col.WORKOUT, Workout.serializer()) }.collectAsState(initial = emptyList())
    val routines by remember { app.repo.observe(Col.ROUTINE, Routine.serializer()) }.collectAsState(initial = emptyList())
    val pending by remember { app.repo.dirtyCount() }.collectAsState(initial = 0)
    val dc = LocalDataColors.current
    val s = day ?: return
    val hour = LocalTime.now().hour
    val greet = when (hour) { in 5..11 -> "Buen día"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" }

    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(38.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("$greet${s.profile.name.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}", style = MaterialTheme.typography.headlineSmall)
                    Muted(prettyDate(date))
                }
                if (st.loggedIn) IconButton(onClick = { scope.launch { toast(app.syncNow()?.let { "No se pudo sincronizar: $it" } ?: "Sincronizado ✓") } }) {
                    BadgedBox(badge = { if (pending > 0) Badge() }) { Icon(Icons.Rounded.Sync, if (pending > 0) "Sincronizar ($pending cambios pendientes)" else "Sincronizar") }
                }
                IconButton(onClick = { nav.go(Route.Settings) }) { Icon(Icons.Rounded.Settings, "Ajustes") }
            }
        }
        // Entrenamiento en curso
        inProgress.firstOrNull { it.value.status != "completado" }?.let { w ->
            item {
                AnahiCard(onClick = { nav.go(Route.Workout(w.id)) }, container = MaterialTheme.colorScheme.primaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (w.value.status == "pausado") "Entrenamiento en pausa" else "Entrenamiento en curso", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("${w.value.name} · ${doneSets(w.value)} series hechas", color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Text("Continuar", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
        // Calorías y macros
        item {
            AnahiCard(onClick = { nav.go(Route.Nutrition) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing((s.consumed.kcal / s.targets.kcal).toFloat(), 128.dp, 12.dp, dc.kcal) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${maxOf(0, s.remainingKcal.toInt())}", style = MaterialTheme.typography.headlineMedium)
                            Text("kcal restantes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        MacroBar("Proteína", s.consumed.protein, s.targets.protein, dc.protein)
                        MacroBar("Carbohidratos", s.consumed.carbs, s.targets.carbs, dc.carbs)
                        MacroBar("Grasas", s.consumed.fat, s.targets.fat, dc.fat)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Muted("${s.consumed.kcal.toInt()} de ${s.targets.kcal} kcal" + if (s.estimatedShare > 0) " · ${s.estimatedShare}% estimado" else "")
            }
        }
        // Hidratación
        item {
            AnahiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing((s.consumed.waterMl / s.targets.waterMl).toFloat(), 56.dp, 7.dp, dc.water) { Icon(Icons.Rounded.WaterDrop, null, tint = dc.water) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Hidratación", style = MaterialTheme.typography.titleMedium)
                        Muted("${fmt(s.consumed.waterMl / 1000)} de ${fmt(s.targets.waterMl / 1000.0)} L")
                    }
                    for (ml in listOf(250, 500)) FilledTonalButton(onClick = { scope.launch { app.repo.addWater(ml.toDouble()); toast("+$ml ml de agua 💧") } }, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(start = 6.dp)) { Text("+$ml") }
                }
            }
        }
        // Entrenamiento de hoy
        item {
            val plan = s.plans.firstOrNull()
            val done = s.workouts.any { it.value.status == "completado" }
            AnahiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FitnessCenter, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("Entrenamiento de hoy", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (done) Pill("Completado ✓")
                }
                Spacer(Modifier.height(8.dp))
                when {
                    done -> Muted("¡Bien hecho! " + s.workouts.filter { it.value.status == "completado" }.joinToString { "${it.value.name} (${it.value.durationSec / 60} min)" })
                    plan != null -> {
                        val r = routines.firstOrNull { it.id == plan.value.routineId }
                        val dayR = r?.value?.days?.getOrNull(plan.value.dayIndex)
                        Text(plan.value.name, style = MaterialTheme.typography.titleLarge)
                        Muted(dayR?.exercises?.joinToString { app.catalog.exById[it.exerciseId]?.name ?: it.name ?: "" } ?: "", maxLines = 2)
                        Spacer(Modifier.height(10.dp))
                        if (s.readiness.level == "baja") Muted("Tu disposición es baja: hoy se sugiere una serie menos por ejercicio.")
                        Button(onClick = {
                            scope.launch {
                                val hist = app.repo.all(Col.WORKOUT, Workout.serializer()).map { it.value }
                                val ex = dayR?.exercises.orEmpty().let { l -> if (s.readiness.level == "baja") l.map { it.copy(sets = maxOf(2, it.sets - 1)) } else l }
                                val id = app.repo.put(Col.WORKOUT, Workout.serializer(), newWorkout(app.catalog, plan.value.name, ex, hist, plan.value.routineId, plan.value.dayIndex, plan.id))
                                nav.go(Route.Workout(id))
                            }
                        }, enabled = dayR != null) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Empezar") }
                    }
                    else -> {
                        Muted("Hoy es día de descanso según tu plan. ¿Te pinta una sesión corta?")
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            scope.launch {
                                val p = s.profile
                                val ses = buildSession(app.catalog, "full", 25, p.equipment, p.goal, p.level, p.injuries, variant = LocalDate.now().dayOfYear, energy = s.mood?.energy ?: 3)
                                val hist = app.repo.all(Col.WORKOUT, Workout.serializer()).map { it.value }
                                nav.go(Route.Workout(app.repo.put(Col.WORKOUT, Workout.serializer(), newWorkout(app.catalog, "Sesión exprés", ses.exercises, hist))))
                            }
                        }) { Text("Sesión exprés de 25 min") }
                    }
                }
            }
        }
        // Disposición (sueño + energía + ánimo)
        item { ReadinessCard(s) }
        // Recomendaciones
        item {
            SectionHeader("Para vos hoy")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in recommendations(s, app.catalog)) AnahiCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(r, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            SectionHeader("Accesos rápidos")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(
                    Triple("Registrar comida", Icons.Rounded.Restaurant, Route.Nutrition), Triple("Hablar con Anahí", Icons.Rounded.ChatBubble, Route.Coach),
                    Triple("Ver progreso", Icons.Rounded.Insights, Route.Progress), Triple("Ejercicios", Icons.Rounded.FitnessCenter, Route.Training),
                )) { (t, i, r) -> AssistChip(onClick = { nav.go(r) }, label = { Text(t) }, leadingIcon = { Icon(i, null, Modifier.size(18.dp)) }) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ReadinessCard(s: DailySummary) {
    val app = LocalApp.current; val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    AnahiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bedtime, null, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(10.dp))
            Text("Cómo estás hoy", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton({ editing = !editing }) { Text(if (editing) "Listo" else "Registrar") }
        }
        if (s.sleep != null || s.mood != null) {
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Disposición", "${s.readiness.score}", Modifier.weight(1f), s.readiness.level)
                StatTile("Sueño", s.sleep?.let { "${fmt(it.hours)} h" } ?: "—", Modifier.weight(1f))
                StatTile("Energía", s.mood?.energy?.let { "$it/5" } ?: "—", Modifier.weight(1f))
            }
            Muted(s.readiness.recommendation)
        } else if (!editing) Muted("Registrá tu sueño y tu energía para ajustar el entrenamiento del día.")
        if (editing) {
            var hours by remember { mutableFloatStateOf((s.sleep?.hours ?: 7.0).toFloat()) }
            FieldLabel("Horas de sueño: ${fmt(Math.round(hours * 2) / 2.0)}")
            Slider(hours, { hours = it }, valueRange = 3f..11f, steps = 15,
                onValueChangeFinished = { scope.launch { app.repo.upsertSleep(Math.round(hours * 2) / 2.0, s.sleep?.quality) } })
            FieldLabel("Calidad del sueño")
            ScalePicker(s.sleep?.quality, { q -> scope.launch { app.repo.upsertSleep(s.sleep?.hours ?: 7.0, q) } }, listOf("😫", "😕", "😐", "🙂", "😴"))
            FieldLabel("Energía")
            ScalePicker(s.mood?.energy, { e -> scope.launch { app.repo.upsertMood(energy = e) } }, listOf("🪫", "😮‍💨", "😐", "💪", "⚡"))
            FieldLabel("Ánimo")
            ScalePicker(s.mood?.mood, { m -> scope.launch { app.repo.upsertMood(mood = m) } }, listOf("😢", "😕", "😐", "😊", "🤩"))
        }
    }
}
