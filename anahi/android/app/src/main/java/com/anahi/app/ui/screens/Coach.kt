package com.anahi.app.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.anahi.app.data.*
import com.anahi.app.media.Images
import com.anahi.app.media.speechIntent
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import java.util.UUID

val TOOL_NAMES = mapOf(
    "log_food" to "Comida registrada", "log_water" to "Agua registrada", "log_body" to "Medidas registradas", "log_sleep" to "Sueño registrado",
    "log_mood" to "Ánimo registrado", "save_routine" to "Rutina guardada", "schedule_workout" to "Entrenamiento agendado", "log_workout" to "Entrenamiento registrado",
    "update_profile" to "Perfil actualizado", "remember" to "Lo recordaré", "delete_entry" to "Registro eliminado", "generate_plan" to "Plan generado",
    "generate_workout" to "Sesión generada", "get_daily_summary" to "Consultó tu día", "get_progress_report" to "Revisó tu progreso", "search_foods" to "Buscó alimentos",
)

@Composable
fun CoachScreen() {
    val app = LocalApp.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val st = LocalSettings.current
    val msgs by remember { app.repo.observe(Col.COACH_MESSAGE, CoachMessage.serializer()) }.collectAsState(initial = emptyList())
    val list = msgs.sortedBy { it.value.at }
    var input by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(list.size, sending) { if (list.isNotEmpty()) listState.animateScrollToItem(list.size + (if (sending) 1 else 0)) }
    val online = st.loggedIn
    val aiMode = online && st.serverAi

    fun send(text: String) {
        val t = text.trim(); if (t.isEmpty() && image == null) return
        val img = image; input = ""; image = null; sending = true
        scope.launch {
            val id = UUID.randomUUID().toString()
            app.repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(today(), "user", t.ifEmpty { "📷 Foto" }, img != null, System.currentTimeMillis()), id)
            var done = false
            if (online) try {
                val r = app.remote.coach(t.ifEmpty { "Analizá esta foto." }, id, img)
                val m = CoachMessage(today(), "assistant", r.text, at = System.currentTimeMillis(), actions = r.actions.map { CoachAction(it) })
                val obj = AppJson.encodeToJsonElement(CoachMessage.serializer(), m).jsonObject
                if (r.messageId != null) app.repo.putSynced(Col.COACH_MESSAGE, r.messageId, obj) else app.repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), m)
                done = true
                app.syncNow() // trae lo que el coach registró en el servidor
            } catch (_: Exception) { }
            if (!done) {
                val r = app.localCoach.reply(t)
                app.repo.put(Col.COACH_MESSAGE, CoachMessage.serializer(), CoachMessage(today(), "assistant", r.text, at = System.currentTimeMillis(), actions = r.actions))
            }
            sending = false
        }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input = it }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u: Uri? ->
        if (u != null) scope.launch { Images.load(ctx, u, 1024)?.let { image = Images.toDataUrl(it) } }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(34.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Anahí Coach", style = MaterialTheme.typography.headlineSmall)
                Muted(if (aiMode) "IA conectada · usa tus datos con tu permiso" else if (online) "Servidor sin IA: modo asistente" else "Modo sin conexión (reglas locales)")
            }
        }
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item {
                AnahiCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("¡Hola! Soy Anahí 🌸", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Puedo registrar comidas, agua y sueño, armarte rutinas, revisar tu progreso y ayudarte a decidir qué comer. No doy diagnósticos médicos: ante dolor o síntomas, consultá a un profesional.",
                        color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            items(list, key = { it.id }) { m -> Bubble(m.value) }
            if (sending) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Muted("Anahí está pensando…") } }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("¿Cuánta proteína me falta hoy?", "Registrá 500 ml de agua", "Dormí 6 horas y estoy cansada", "Rutina de 30 min con mancuernas", "Compará mis últimas 4 semanas", "¿Qué ceno con lo que me queda?")) { s ->
                SuggestionChip({ send(s) }, { Text(s) }, enabled = !sending)
            }
        }
        image?.let {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("📷 Foto adjunta"); TextButton({ image = null }) { Text("Quitar") }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (aiMode) IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Rounded.AddPhotoAlternate, "Adjuntar foto") }
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Escribile a Anahí…") }, maxLines = 4, shape = RoundedCornerShape(24.dp))
            if (input.isBlank() && image == null) IconButton({ runCatching { voice.launch(speechIntent("Hablale a Anahí")) } }) { Icon(Icons.Rounded.Mic, "Dictar") }
            else FilledIconButton({ send(input) }, enabled = !sending) { Icon(Icons.AutoMirrored.Rounded.Send, "Enviar") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(m: CoachMessage) {
    val mine = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(20.dp, 20.dp, if (mine) 6.dp else 20.dp, if (mine) 20.dp else 6.dp))
                .background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
        ) {
            Text(m.text, color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            val acts = m.actions.filter { it.tool in TOOL_NAMES && it.tool.startsWith("get_").not() }
            if (acts.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (a in acts.distinctBy { it.tool }) Pill((if (a.ok) "✓ " else "✗ ") + TOOL_NAMES[a.tool])
            }
        }
    }
}
