package com.anahi.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anahi.app.BuildConfig
import com.anahi.app.data.*
import com.anahi.app.data.sync.ApiException
import com.anahi.app.domain.*
import com.anahi.app.health.HealthConnectManager
import com.anahi.app.ui.*
import com.anahi.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen() {
    val app = LocalApp.current; val st = LocalSettings.current; val toast = LocalSnack.current; val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by remember { app.repo.profile() }.collectAsState(initial = Profile())
    val pending by remember { app.repo.dirtyCount() }.collectAsState(initial = 0)
    var editProfile by remember { mutableStateOf(false) }
    var editTargets by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    var chatgpt by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }

    val exportDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching { val json = app.repo.exportJson(); withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } } }
                .onSuccess { toast("Exportado ✓") }.onFailure { toast("No se pudo exportar: ${it.message}") }
        }
    }
    val importDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { val txt = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().readText() }; app.repo.importJson(txt) }
                .onSuccess { toast("Importados $it registros ✓") }.onFailure { toast("Archivo no válido: ${it.message}") }
        }
    }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) toast("Sin permiso de notificaciones: los recordatorios no se mostrarán") }
    val hcPerm = rememberLauncherForActivityResult(app.health.permissionContract()) { granted ->
        scope.launch {
            if (granted.containsAll(HealthConnectManager.PERMISSIONS)) {
                app.settings.setHealthConnect(true)
                val n = runCatching { app.health.importRecent(30) }.getOrElse { toast("Error: ${it.message}"); return@launch }
                toast("Health Connect conectado · $n registros importados")
            } else toast("Permisos de Health Connect no otorgados")
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubTopBar("Ajustes")
        LazyColumn(contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                AnahiCard {
                    SettingRow(Icons.Rounded.Person, "Perfil", "${profile.name} · ${GOALS[profile.goal]?.label} · ${profile.daysPerWeek} días/sem") { editProfile = true }
                    val t = computeTargets(profile)
                    SettingRow(Icons.Rounded.Flag, "Metas diarias", "${t.kcal} kcal · ${t.protein} g prot · ${t.waterMl} ml agua" + if (profile.targets != ManualTargets()) " (ajustadas)" else " (calculadas)") { editTargets = true }
                }
            }
            item {
                AnahiCard {
                    Text("Cuenta y sincronización", style = MaterialTheme.typography.titleMedium)
                    if (st.loggedIn) {
                        Muted("${st.email} · ${st.serverUrl}")
                        Muted(if (st.lastSyncError != null) "Último error: ${st.lastSyncError}" else if (st.lastSync > 0) "Última sincronización: ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, ES).format(Date(st.lastSync))}" else "Aún sin sincronizar")
                        Muted(if (pending > 0) "$pending cambios pendientes de subir" else "Todo sincronizado")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            Button({ scope.launch { toast(app.syncNow()?.let { "Error: $it" } ?: "Sincronizado ✓") } }) { Text("Sincronizar ahora") }
                            OutlinedButton({ scope.launch {
                                runCatching { app.api.call(st.serverUrl, "/api/auth/logout", "POST", app.settings.token()) }
                                app.settings.logout(); toast("Sesión cerrada. Tus datos siguen en el teléfono.")
                            } }) { Text("Cerrar sesión") }
                        }
                    } else {
                        Muted("Sin cuenta, todo funciona en el teléfono. Conectá tu cuenta para sincronizar con la plataforma web, usar la IA y ChatGPT.")
                        Button({ account = true }, Modifier.padding(top = 8.dp)) { Text("Conectar cuenta") }
                    }
                }
            }
            item {
                AnahiCard {
                    SettingRow(Icons.Rounded.AutoAwesome, "ChatGPT", "Usá a Anahí dentro de ChatGPT con acceso autorizado a tus datos") { chatgpt = true }
                }
            }
            item {
                AnahiCard {
                    Text("Apariencia", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(linkedMapOf("system" to "Según el sistema", "light" to "Claro", "dark" to "Oscuro"), st.theme) { v -> scope.launch { app.settings.setTheme(v) } }
                }
            }
            item {
                AnahiCard {
                    Text("Recordatorios inteligentes", style = MaterialTheme.typography.titleMedium)
                    Muted("Solo avisan si hace falta: por ejemplo, agua si vas atrasada respecto a tu meta del día.")
                    fun toggle(kind: String, v: Boolean) = scope.launch {
                        if (v && Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        app.settings.setReminder(kind, v)
                    }
                    SwitchRow("Hidratación", st.remindWater) { toggle("water", it) }
                    SwitchRow("Entrenamiento planificado", st.remindWorkout) { toggle("workout", it) }
                    SwitchRow("Pesaje semanal (lunes)", st.remindWeigh) { toggle("weigh", it) }
                }
            }
            item {
                AnahiCard {
                    Text("Health Connect", style = MaterialTheme.typography.titleMedium)
                    val status = remember { app.health.availability() }
                    when (status) {
                        HealthConnectManager.Availability.Available -> {
                            Muted(if (st.healthConnect) "Conectado: importa peso y sueño; exporta tus pesajes." else "Importá peso y sueño desde tu reloj o balanza, y exportá tus pesajes.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                if (!st.healthConnect) Button({ hcPerm.launch(HealthConnectManager.PERMISSIONS) }) { Text("Conectar") }
                                else {
                                    Button({ scope.launch { toast(runCatching { "Importados ${app.health.importRecent(30)} registros" }.getOrElse { "Error: ${it.message}" }) } }) { Text("Importar ahora") }
                                    OutlinedButton({ scope.launch { app.settings.setHealthConnect(false) } }) { Text("Desconectar") }
                                }
                            }
                        }
                        HealthConnectManager.Availability.NeedsUpdate -> Muted("Instalá o actualizá Health Connect desde Play Store para usar esta función.")
                        HealthConnectManager.Availability.Unavailable -> Muted("Health Connect no está disponible en este dispositivo.")
                    }
                }
            }
            item {
                AnahiCard {
                    Text("Tus datos", style = MaterialTheme.typography.titleMedium)
                    Muted("Exportá una copia completa (JSON, compatible con la web) o importá una copia anterior. Al importar se conserva el dato más reciente.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton({ exportDoc.launch("anahi-${today()}.json") }) { Icon(Icons.Rounded.Download, null); Text(" Exportar") }
                        OutlinedButton({ importDoc.launch(arrayOf("application/json", "*/*")) }) { Icon(Icons.Rounded.Upload, null); Text(" Importar") }
                    }
                    TextButton({ confirmWipe = true }) { Text("Borrar datos de este teléfono", color = MaterialTheme.colorScheme.error) }
                }
            }
            item {
                AnahiCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Logo(40.dp); Spacer(Modifier.width(10.dp))
                        Column { Text("Anahí – Fuerza que florece", style = MaterialTheme.typography.titleMedium); Muted("Versión ${BuildConfig.VERSION_NAME}") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Muted("Anahí brinda información general de bienestar y estimaciones; no reemplaza a profesionales de la salud ni realiza diagnósticos. Tus datos se guardan en tu teléfono y, si conectás una cuenta, en tu propio servidor. No hay publicidad ni venta de datos.")
                    Muted("Datos de productos: Open Food Facts (ODbL). Tipografías: Fraunces y Manrope (SIL OFL).", Modifier.padding(top = 6.dp))
                }
            }
        }
    }
    if (editProfile) FullDialog("Perfil", { editProfile = false }) {
        var p by remember { mutableStateOf(profile) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
            BasicsFields(p) { p = it }; GoalFields(p) { p = it }; TrainingFields(p) { p = it }
            Button({ scope.launch { app.repo.saveProfile(p); editProfile = false; toast("Perfil guardado") } }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Guardar") }
        }
    }
    if (editTargets) {
        val auto = computeTargets(profile.copy(targets = ManualTargets()))
        var k by remember { mutableStateOf(profile.targets.kcal?.let { fmt(it) } ?: "") }
        var p by remember { mutableStateOf(profile.targets.protein?.let { fmt(it) } ?: "") }
        var c by remember { mutableStateOf(profile.targets.carbs?.let { fmt(it) } ?: "") }
        var f by remember { mutableStateOf(profile.targets.fat?.let { fmt(it) } ?: "") }
        var w by remember { mutableStateOf(profile.targets.waterMl?.let { fmt(it) } ?: "") }
        AlertDialog(onDismissRequest = { editTargets = false }, title = { Text("Metas diarias") }, text = {
            Column {
                Muted("Calculadas (Mifflin-St Jeor): ${auto.kcal} kcal · ${auto.protein} g P · ${auto.carbs} g C · ${auto.fat} g G · ${auto.waterMl} ml. Dejá vacío para usar el cálculo. Si tenés indicaciones de un profesional, cargalas acá.")
                NumberField("Calorías", k, { k = it }, Modifier.fillMaxWidth(), "kcal")
                NumberField("Proteína", p, { p = it }, Modifier.fillMaxWidth(), "g")
                NumberField("Carbohidratos", c, { c = it }, Modifier.fillMaxWidth(), "g")
                NumberField("Grasas", f, { f = it }, Modifier.fillMaxWidth(), "g")
                NumberField("Agua", w, { w = it }, Modifier.fillMaxWidth(), "ml")
            }
        }, confirmButton = {
            Button({
                scope.launch { app.repo.saveProfile(profile.copy(targets = ManualTargets(k.toDoubleOrNull(), p.toDoubleOrNull(), c.toDoubleOrNull(), f.toDoubleOrNull(), w.toDoubleOrNull()))); editTargets = false; toast("Metas guardadas") }
            }) { Text("Guardar") }
        }, dismissButton = { TextButton({ editTargets = false }) { Text("Cancelar") } })
    }
    if (account) AccountDialog { account = false }
    if (chatgpt) ChatGptDialog { chatgpt = false }
    if (confirmWipe) AlertDialog(onDismissRequest = { confirmWipe = false }, title = { Text("¿Borrar los datos del teléfono?") },
        text = { Text(if (st.loggedIn) "Se borran los datos locales y se cierra la sesión. Lo que ya se sincronizó sigue en tu cuenta." else "Se borra todo lo registrado en este teléfono. Exportá una copia antes si la querés conservar.") },
        confirmButton = { TextButton({ scope.launch { app.db.records().clear(); app.settings.logout(); app.settings.setOnboarded(false); confirmWipe = false } }) { Text("Borrar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancelar") } })
}

@Composable
fun FullDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column { SubTopBarSimple(title, onDismiss); content() } }
    }
}

@Composable
private fun SettingRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    ListItem(headlineContent = { Text(title) }, supportingContent = { Text(sub) }, leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, null) }, colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(checked, onChange) }
}

@Composable
private fun AccountDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current; val toast = LocalSnack.current; val scope = rememberCoroutineScope(); val st = LocalSettings.current
    var server by remember { mutableStateOf(st.serverUrl.ifBlank { BuildConfig.DEFAULT_SERVER }) }
    var email by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (register) "Crear cuenta" else "Conectar cuenta") }, text = {
        Column {
            OutlinedTextField(server, { server = it.trim() }, label = { Text("Servidor") }, placeholder = { Text("https://anahi.tu-dominio.com") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(email, { email = it.trim() }, label = { Text("Correo") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(pass, { pass = it }, label = { Text("Contraseña") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                supportingText = { if (register) Text("Mínimo 8 caracteres") })
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(register, { register = it }); Text("Es una cuenta nueva") }
            Muted("Tus datos del teléfono se suben a la cuenta y se combinan con los de la web sin duplicados.")
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        Button({
            busy = true; err = null
            scope.launch {
                try {
                    val base = server.trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }
                    val token = app.remote.login(base, email, pass, register, app.repo.profileNow().name)
                    app.settings.setServer(base); app.settings.login(email, token)
                    app.db.records().markAllDirty() // sube todo lo local (LWW evita duplicados)
                    val e = app.syncNow()
                    toast(e?.let { "Conectada, pero la sincronización falló: $it" } ?: "Cuenta conectada y sincronizada ✓"); onDismiss()
                } catch (e: ApiException) { err = e.message } catch (e: IllegalArgumentException) { err = e.message } catch (e: Exception) { err = "No se pudo conectar: ${e.message}" } finally { busy = false }
            }
        }, enabled = !busy && server.isNotBlank() && email.contains('@') && pass.length >= (if (register) 8 else 1)) { Text(if (busy) "Conectando…" else "Conectar") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
}

@Composable
private fun ChatGptDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current; val st = LocalSettings.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val toast = LocalSnack.current
    var token by remember { mutableStateOf<String?>(null) }
    fun copy(label: String, v: String) { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, v)); toast("Copiado") }
    FullDialog("Anahí en ChatGPT", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!st.loggedIn) { Muted("Primero conectá tu cuenta a un servidor Anahí (Ajustes › Cuenta). ChatGPT accede a tus datos a través de ese servidor."); return@Column }
            Text("Opción A · App/conector MCP (modo desarrollador)", style = MaterialTheme.typography.titleMedium)
            Muted("En ChatGPT: Configuración › Aplicaciones y conectores › Avanzado › Modo desarrollador › Crear. Pegá esta URL y elegí OAuth; ChatGPT te pedirá iniciar sesión en Anahí.")
            OutlinedCard(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text("${st.serverUrl}/mcp", Modifier.weight(1f)); TextButton({ copy("MCP", "${st.serverUrl}/mcp") }) { Text("Copiar") } } }
            Text("Opción B · GPT personalizado con Acciones", style = MaterialTheme.typography.titleMedium)
            Muted("En ChatGPT: Explorar GPT › Crear › Configurar › Crear acción › Importar desde URL. Autenticación: Clave de API, tipo Bearer, con un token personal.")
            OutlinedCard(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text("${st.serverUrl}/openapi.json", Modifier.weight(1f)); TextButton({ copy("OpenAPI", "${st.serverUrl}/openapi.json") }) { Text("Copiar") } } }
            Button({
                scope.launch {
                    runCatching { app.api.call(st.serverUrl, "/api/tokens", "POST", app.settings.token(), buildJsonObject { put("label", "ChatGPT (desde Android)") }).jsonObject["token"]!!.jsonPrimitive.content }
                        .onSuccess { token = it }.onFailure { toast("No se pudo crear: ${it.message}") }
                }
            }) { Text("Crear token personal") }
            token?.let {
                AnahiCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text("Guardalo ahora: no se vuelve a mostrar. Podés revocarlo desde la web.", color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(vertical = 6.dp))
                    TextButton({ copy("Token", it) }) { Text("Copiar token") }
                }
            }
            Muted("Lo que registres desde ChatGPT aparece en la app en la próxima sincronización (automática cada 15 minutos o con \"Sincronizar ahora\").")
        }
    }
}
