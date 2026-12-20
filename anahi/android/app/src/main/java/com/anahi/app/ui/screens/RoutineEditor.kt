package com.anahi.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.domain.alternativesFor
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun RoutineEditorScreen(id: String) {
    val app = LocalApp.current; val nav = LocalNav.current; val toast = LocalSnack.current; val scope = rememberCoroutineScope()
    val profile by remember { app.repo.profile() }.collectAsState(initial = Profile())
    var r by remember { mutableStateOf<Routine?>(null) }
    LaunchedEffect(id) { r = app.repo.get(Col.ROUTINE, Routine.serializer(), id)?.value }
    val rt = r ?: run { SubTopBar("Rutina"); return }
    var picker by remember { mutableStateOf<Pair<Int, Int?>?>(null) } // (día, índice a reemplazar o null = agregar)
    var confirmDelete by remember { mutableStateOf(false) }
    fun setDay(i: Int, f: (RoutineDay) -> RoutineDay) { r = rt.copy(days = rt.days.mapIndexed { j, d -> if (j == i) f(d) else d }) }

    Column(Modifier.fillMaxSize()) {
        SubTopBar("Editar rutina") {
            IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Eliminar rutina") }
            TextButton({ scope.launch { app.repo.put(Col.ROUTINE, Routine.serializer(), rt, id); toast("Rutina guardada"); nav.back() } }) { Text("Guardar") }
        }
        LazyColumn(contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                OutlinedTextField(rt.name, { r = rt.copy(name = it) }, label = { Text("Nombre") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(rt.notes, { r = rt.copy(notes = it) }, label = { Text("Notas") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            itemsIndexed(rt.days) { di, d ->
                AnahiCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(d.name, { v -> setDay(di) { it.copy(name = v) } }, Modifier.weight(1f), singleLine = true, label = { Text("Día ${di + 1}") })
                        IconButton({ r = rt.copy(days = rt.days.filterIndexed { j, _ -> j != di }) }, enabled = rt.days.size > 1) { Icon(Icons.Rounded.Close, "Quitar día") }
                    }
                    for ((ei, e) in d.exercises.withIndex()) {
                        val ex = app.catalog.exById[e.exerciseId]
                        Column(Modifier.padding(top = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MannequinThumb(ex?.let { app.catalog.motions[it.motion] }, ex?.props.orEmpty(), Modifier.size(40.dp).clip(MaterialTheme.shapes.small))
                                Spacer(Modifier.width(8.dp))
                                Text(ex?.name ?: e.name ?: "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton({ if (ei > 0) setDay(di) { it.copy(exercises = it.exercises.toMutableList().apply { add(ei - 1, removeAt(ei)) }) } }, Modifier.size(32.dp)) { Icon(Icons.Rounded.KeyboardArrowUp, "Subir") }
                                IconButton({ picker = di to ei }, Modifier.size(32.dp)) { Icon(Icons.Rounded.SwapHoriz, "Cambiar") }
                                IconButton({ setDay(di) { it.copy(exercises = it.exercises.filterIndexed { k, _ -> k != ei }) } }, Modifier.size(32.dp)) { Icon(Icons.Rounded.DeleteOutline, "Quitar") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                fun upd(f: (RoutineExercise) -> RoutineExercise) = setDay(di) { it.copy(exercises = it.exercises.mapIndexed { k, x -> if (k == ei) f(x) else x }) }
                                LabeledStepper("Series", e.sets.toDouble(), 1.0, Modifier.weight(1f)) { v -> upd { it.copy(sets = v.toInt().coerceAtLeast(1)) } }
                                LabeledStepper(if (e.unit == "segundos") "Seg" else "Reps", e.reps.toDouble(), if (e.unit == "segundos") 5.0 else 1.0, Modifier.weight(1f)) { v -> upd { it.copy(reps = v.toInt().coerceAtLeast(1)) } }
                                LabeledStepper("Desc. s", e.rest.toDouble(), 15.0, Modifier.weight(1f)) { v -> upd { it.copy(rest = v.toInt()) } }
                            }
                        }
                    }
                    TextButton({ picker = di to null }) { Icon(Icons.Rounded.Add, null); Text(" Agregar ejercicio") }
                }
            }
            item { OutlinedButton({ r = rt.copy(days = rt.days + RoutineDay("Día ${rt.days.size + 1}")) }) { Icon(Icons.Rounded.Add, null); Text(" Agregar día") } }
        }
    }
    picker?.let { (di, ei) ->
        var q by remember { mutableStateOf("") }
        val cur = ei?.let { rt.days[di].exercises[it] }
        val base = remember(cur) { cur?.let { alternativesFor(app.catalog, it.exerciseId, profile.equipment) } }
        val list = remember(q, base) {
            if (q.isBlank() && base != null) base else app.catalog.exercises.filter { norm(it.name + " " + it.group).contains(norm(q)) }.sortedByDescending { app.catalog.canDo(it, profile.equipment) }
        }
        AlertDialog(onDismissRequest = { picker = null }, title = { Text(if (ei == null) "Agregar ejercicio" else "Cambiar ejercicio") }, text = {
            Column {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Buscar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (q.isBlank() && base != null) Muted("Sugerencias compatibles con tu equipo:", Modifier.padding(top = 6.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list, key = { it.id }) { a ->
                        ListItem(headlineContent = { Text(a.name) }, supportingContent = { Text(GROUP_NAMES[a.group] + if (!app.catalog.canDo(a, profile.equipment)) " · requiere equipo que no marcaste" else "") },
                            modifier = Modifier.clip(MaterialTheme.shapes.medium).let { it },
                            trailingContent = {
                                TextButton({
                                    val re = RoutineExercise(a.id, a.name, cur?.sets ?: a.defaults.sets, cur?.reps ?: a.defaults.reps, cur?.rest ?: a.defaults.rest, if (a.kind == "time") "segundos" else "reps")
                                    setDay(di) { d -> d.copy(exercises = if (ei == null) d.exercises + re else d.exercises.mapIndexed { k, x -> if (k == ei) re else x }) }
                                    picker = null
                                }) { Text("Elegir") }
                            })
                    }
                }
            }
        }, confirmButton = { TextButton({ picker = null }) { Text("Cerrar") } })
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("¿Eliminar rutina?") }, text = { Text("Se quita de todos tus dispositivos. Los entrenamientos ya hechos se conservan.") },
        confirmButton = { TextButton({ scope.launch { app.repo.delete(Col.ROUTINE, id); confirmDelete = false; toast("Rutina eliminada"); nav.back() } }) { Text("Eliminar") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } })
}

@Composable
fun LabeledStepper(label: String, value: Double, step: Double, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Stepper(value, step, onChange = onChange)
    }
}
