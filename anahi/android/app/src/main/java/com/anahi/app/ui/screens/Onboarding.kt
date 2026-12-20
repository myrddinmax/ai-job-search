package com.anahi.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.domain.*
import com.anahi.app.ui.LocalApp
import com.anahi.app.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var p by remember { mutableStateOf(Profile(equipment = listOf("mancuernas", "banda"))) }
    var busy by remember { mutableStateOf(false) }
    val steps = 4
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 22.dp)) {
        LinearProgressIndicator({ (step + 1) / steps.toFloat() }, Modifier.fillMaxWidth().padding(top = 12.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 18.dp)) {
            AnimatedContent(step, label = "ob") { s ->
                Column {
                    when (s) {
                        0 -> {
                            Spacer(Modifier.height(30.dp))
                            Logo(96.dp, Modifier.align(Alignment.CenterHorizontally))
                            Spacer(Modifier.height(18.dp))
                            Text("Anahí", style = MaterialTheme.typography.displaySmall, modifier = Modifier.align(Alignment.CenterHorizontally))
                            Text("Fuerza que florece", style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterHorizontally))
                            Spacer(Modifier.height(28.dp))
                            Text("Tu entrenadora, asistente de nutrición y compañera de progreso. Contame un poco de vos para personalizar tus metas y tu plan.", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(16.dp))
                            for (t in listOf("Rutinas a tu medida, con animaciones 3D de cada ejercicio", "Registro de comidas por foto, código de barras, etiqueta, voz o texto", "Progreso, sueño, hidratación y ánimo en un solo lugar", "Funciona sin conexión; sincroniza con la web y ChatGPT si conectás tu cuenta"))
                                Row(Modifier.padding(vertical = 4.dp)) { Text("🌿  "); Text(t, style = MaterialTheme.typography.bodyMedium) }
                            Spacer(Modifier.height(16.dp))
                            Muted("Tus datos quedan en tu teléfono. Anahí no reemplaza el consejo de profesionales de la salud.")
                        }
                        1 -> { Text("Sobre vos", style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.height(10.dp)); BasicsFields(p) { p = it } }
                        2 -> { Text("Tu objetivo", style = MaterialTheme.typography.headlineMedium); GoalFields(p) { p = it } }
                        else -> { Text("Tu entrenamiento", style = MaterialTheme.typography.headlineMedium); TrainingFields(p) { p = it } }
                    }
                }
            }
        }
        val valid = when (step) { 1 -> p.name.isNotBlank() && (p.age ?: 0) in 13..100 && (p.heightCm ?: 0.0) in 120.0..230.0 && (p.weightKg ?: 0.0) in 30.0..300.0; else -> true }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) OutlinedButton({ step-- }, Modifier.weight(1f)) { Text("Atrás") }
            Button(
                onClick = {
                    if (step < steps - 1) step++ else scope.launch {
                        busy = true
                        app.repo.saveProfile(p)
                        p.weightKg?.let { app.repo.put(Col.BODY, BodyEntry.serializer(), BodyEntry(today(), weightKg = it)) }
                        val r = generateRoutine(app.catalog, p)
                        val rid = app.repo.put(Col.ROUTINE, Routine.serializer(), r)
                        for (pe in schedulePlan(rid, r, today(), 4, trainingWeekdays(p.daysPerWeek))) app.repo.put(Col.PLAN, PlanEntry.serializer(), pe)
                        app.settings.setOnboarded(true)
                    }
                },
                enabled = valid && !busy, modifier = Modifier.weight(1f),
            ) { Text(if (step == 0) "Empezar" else if (step < steps - 1) "Siguiente" else "Crear mi plan") }
        }
        if (step == 1 && !valid) Muted("Completá nombre, edad, altura y peso para calcular tus metas.", Modifier.padding(bottom = 8.dp))
    }
}
