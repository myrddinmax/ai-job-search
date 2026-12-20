package com.anahi.app.ui.screens

import android.provider.Settings as SysSettings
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anahi.app.data.EQUIPMENT_NAMES
import com.anahi.app.data.GROUP_NAMES
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseDetailScreen(id: String) {
    val app = LocalApp.current; val nav = LocalNav.current; val ctx = LocalContext.current
    val e = app.catalog.exById[id] ?: run { SubTopBar("Ejercicio"); Muted("No encontrado"); return }
    val motion = app.catalog.motions[e.motion]
    val reduce = remember { runCatching { SysSettings.Global.getFloat(ctx.contentResolver, SysSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    Column(Modifier.fillMaxSize()) {
        SubTopBar(e.name)
        LazyColumn(contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { if (motion != null) MannequinViewer(motion, e.props, reduceMotion = reduce) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(GROUP_NAMES[e.group] ?: e.group, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    Pill(listOf("", "Principiante", "Intermedio", "Avanzado")[e.level])
                    Pill(if (e.equipment.isEmpty()) "Peso corporal" else e.equipment.joinToString { q -> q.split('|').joinToString(" o ") { EQUIPMENT_NAMES[it] ?: it } })
                    Pill("${e.defaults.sets} × ${e.defaults.reps}${if (e.kind == "time") " s" else ""}")
                }
                Spacer(Modifier.height(8.dp))
                Muted("Músculos: " + e.muscles.joinToString())
            }
            item {
                AnahiCard {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.TipsAndUpdates, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp)); Text("Técnica", style = MaterialTheme.typography.titleMedium) }
                    for ((i, c) in e.cues.withIndex()) Text("${i + 1}. $c", Modifier.padding(top = 6.dp))
                }
            }
            item {
                AnahiCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Air, null, tint = MaterialTheme.colorScheme.onSecondaryContainer); Spacer(Modifier.width(8.dp)); Text("Respiración", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                    Text(e.breathing, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            item {
                AnahiCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.onTertiaryContainer); Spacer(Modifier.width(8.dp)); Text("Errores comunes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer) }
                    for (c in e.errors) Text("• $c", Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
            val alts = e.alternatives.mapNotNull { app.catalog.exById[it] }
            if (alts.isNotEmpty()) item {
                SectionHeader("Alternativas")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(alts) { a ->
                        Card(onClick = { nav.go(Route.Exercise(a.id)) }, modifier = Modifier.width(140.dp), shape = MaterialTheme.shapes.large) {
                            MannequinThumb(app.catalog.motions[a.motion], a.props, Modifier.fillMaxWidth().height(110.dp))
                            Text(a.name, Modifier.padding(10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            item { Muted("Si sentís dolor (no esfuerzo), detenete. Ante lesiones, consultá a un profesional de la salud.") }
        }
    }
}
