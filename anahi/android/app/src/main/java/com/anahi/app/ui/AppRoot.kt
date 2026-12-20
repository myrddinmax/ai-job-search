package com.anahi.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.anahi.app.AnahiApp
import com.anahi.app.data.SettingsState
import com.anahi.app.ui.screens.*
import com.anahi.app.ui.theme.AnahiTheme
import kotlinx.coroutines.launch

sealed interface Route {
    data object Home : Route; data object Training : Route; data object Nutrition : Route; data object Progress : Route; data object Coach : Route
    data object Settings : Route
    data class Exercise(val id: String) : Route
    data class Workout(val id: String) : Route
    data class RoutineEdit(val id: String) : Route
}

class Navigator(start: Route) {
    val stack = mutableStateListOf(start)
    val current get() = stack.last()
    fun go(r: Route) { if (r in TABS.map { it.route }) { stack.clear(); stack.add(r) } else stack.add(r) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else if (current != Route.Home) { stack[0] = Route.Home; true } else false
}

data class Tab(val route: Route, val label: String, val icon: ImageVector, val selected: ImageVector)
val TABS = listOf(
    Tab(Route.Home, "Inicio", Icons.Outlined.Spa, Icons.Rounded.Spa),
    Tab(Route.Training, "Entrenar", Icons.Outlined.FitnessCenter, Icons.Rounded.FitnessCenter),
    Tab(Route.Nutrition, "Nutrición", Icons.Outlined.Restaurant, Icons.Rounded.Restaurant),
    Tab(Route.Progress, "Progreso", Icons.Outlined.Insights, Icons.Rounded.Insights),
    Tab(Route.Coach, "Coach", Icons.Outlined.ChatBubbleOutline, Icons.Rounded.ChatBubble),
)

val LocalApp = staticCompositionLocalOf<AnahiApp> { error("Sin app") }
val LocalNav = staticCompositionLocalOf<Navigator> { error("Sin navegación") }
val LocalSnack = staticCompositionLocalOf<(String) -> Unit> { {} }
val LocalSettings = staticCompositionLocalOf { SettingsState() }

@Composable
fun AnahiRoot(app: AnahiApp, startRoute: String? = null) {
    val settings by app.settings.state.collectAsState(initial = null)
    val s = settings
    AnahiTheme(s?.theme ?: "system") {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            when {
                s == null -> Box(Modifier.fillMaxSize())
                !s.onboarded -> CompositionLocalProvider(LocalApp provides app, LocalSettings provides s) { OnboardingScreen() }
                else -> MainShell(app, s, startRoute)
            }
        }
    }
}

@Composable
fun MainShell(app: AnahiApp, s: SettingsState, startRoute: String? = null, initial: Route? = null) {
    val nav = remember { Navigator(initial ?: when (startRoute) { "nutricion" -> Route.Nutrition; "entrenar" -> Route.Training; "progreso" -> Route.Progress; else -> Route.Home }) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { m -> scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } }
    BackHandler(enabled = nav.stack.size > 1 || nav.current != Route.Home) { nav.back() }
    CompositionLocalProvider(LocalApp provides app, LocalNav provides nav, LocalSnack provides toast, LocalSettings provides s) {
        val isTab = TABS.any { it.route == nav.current }
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = {
                if (isTab) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    for (t in TABS) {
                        val sel = nav.current == t.route
                        NavigationBarItem(sel, { nav.go(t.route) }, { Icon(if (sel) t.selected else t.icon, null) },
                            label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
            },
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                AnimatedContent(nav.current, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "nav") { r ->
                    when (r) {
                        Route.Home -> HomeScreen()
                        Route.Training -> TrainingScreen()
                        Route.Nutrition -> NutritionScreen()
                        Route.Progress -> ProgressScreen()
                        Route.Coach -> CoachScreen()
                        Route.Settings -> SettingsScreen()
                        is Route.Exercise -> ExerciseDetailScreen(r.id)
                        is Route.Workout -> WorkoutScreen(r.id)
                        is Route.RoutineEdit -> RoutineEditorScreen(r.id)
                    }
                }
            }
        }
    }
}

/** Barra superior común para pantallas secundarias. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubTopBar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    val nav = LocalNav.current
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") } },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}
