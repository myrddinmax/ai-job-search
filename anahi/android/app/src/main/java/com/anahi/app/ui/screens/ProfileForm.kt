package com.anahi.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.anahi.app.data.EQUIPMENT_NAMES
import com.anahi.app.data.Profile
import com.anahi.app.domain.ACTIVITY_NAMES
import com.anahi.app.domain.GOALS
import com.anahi.app.domain.fmt
import com.anahi.app.ui.components.NumberField

/** Bloques del formulario de perfil (usados en la bienvenida y en Ajustes). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(options: Map<String, String>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((k, v) in options) FilterChip(selected == k, { onSelect(k) }, { Text(v) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiChips(options: Map<String, String>, selected: List<String>, onChange: (List<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((k, v) in options) {
            val on = k in selected
            FilterChip(on, { onChange(if (on) selected - k else selected + k) }, { Text(v) })
        }
    }
}

@Composable
fun FieldLabel(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))

@Composable
fun BasicsFields(p: Profile, onChange: (Profile) -> Unit) {
    OutlinedTextField(p.name, { onChange(p.copy(name = it)) }, label = { Text("¿Cómo te llamás?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    FieldLabel("Sexo (para estimar el gasto energético)")
    ChoiceChips(linkedMapOf("f" to "Femenino", "m" to "Masculino"), p.sex) { onChange(p.copy(sex = it)) }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var age by remember { mutableStateOf(p.age?.toString() ?: "") }
        var h by remember { mutableStateOf(p.heightCm?.let { fmt(it) } ?: "") }
        var w by remember { mutableStateOf(p.weightKg?.let { fmt(it) } ?: "") }
        NumberField("Edad", age, { age = it; onChange(p.copy(age = it.toIntOrNull())) }, Modifier.weight(1f), "años", decimal = false)
        NumberField("Altura", h, { h = it; onChange(p.copy(heightCm = it.toDoubleOrNull())) }, Modifier.weight(1f), "cm")
        NumberField("Peso", w, { w = it; onChange(p.copy(weightKg = it.toDoubleOrNull())) }, Modifier.weight(1f), "kg")
    }
}

@Composable
fun GoalFields(p: Profile, onChange: (Profile) -> Unit) {
    FieldLabel("Objetivo principal")
    ChoiceChips(GOALS.mapValues { it.value.label }, p.goal) { onChange(p.copy(goal = it)) }
    FieldLabel("Actividad diaria")
    ChoiceChips(ACTIVITY_NAMES, p.activity) { onChange(p.copy(activity = it)) }
    FieldLabel("Nivel de entrenamiento")
    ChoiceChips(linkedMapOf("1" to "Principiante", "2" to "Intermedio", "3" to "Avanzado"), p.level.toString()) { onChange(p.copy(level = it.toInt())) }
}

@Composable
fun TrainingFields(p: Profile, onChange: (Profile) -> Unit) {
    FieldLabel("¿Dónde entrenás?")
    ChoiceChips(linkedMapOf("casa" to "En casa", "gimnasio" to "Gimnasio", "aire_libre" to "Al aire libre"), p.location) { loc ->
        onChange(p.copy(location = loc, equipment = if (loc == "gimnasio") EQUIPMENT_NAMES.keys.toList() else p.equipment))
    }
    FieldLabel("Equipamiento disponible")
    MultiChips(EQUIPMENT_NAMES, p.equipment) { onChange(p.copy(equipment = it)) }
    FieldLabel("Días por semana: ${p.daysPerWeek}")
    Slider(p.daysPerWeek.toFloat(), { onChange(p.copy(daysPerWeek = it.toInt())) }, valueRange = 1f..7f, steps = 5)
    FieldLabel("Minutos por sesión: ${p.minutesPerSession}")
    Slider(p.minutesPerSession.toFloat(), { onChange(p.copy(minutesPerSession = (it / 5).toInt() * 5)) }, valueRange = 15f..120f, steps = 20)
    OutlinedTextField(p.injuries, { onChange(p.copy(injuries = it)) }, label = { Text("Lesiones o molestias (opcional)") },
        supportingText = { Text("Ej.: rodilla, hombro, lumbar. Se excluyen ejercicios que las cargan.") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(p.dietPreferences, { onChange(p.copy(dietPreferences = it)) }, label = { Text("Preferencias alimentarias (opcional)") },
        supportingText = { Text("Ej.: vegetariana, sin lactosa, comida paraguaya") }, modifier = Modifier.fillMaxWidth())
}
