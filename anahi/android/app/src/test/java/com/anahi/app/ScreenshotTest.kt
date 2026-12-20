package com.anahi.app

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.anahi.app.data.SettingsState
import com.anahi.app.ui.*
import com.anahi.app.ui.screens.OnboardingScreen
import com.anahi.app.ui.theme.AnahiTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Capturas de todas las pantallas (claro y oscuro) renderizadas con datos de ejemplo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()

    @Before fun seed() = runBlocking { Seed.fill(app) }

    private fun settle() {
        repeat(40) {
            rule.mainClock.advanceTimeBy(80)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
    }

    private fun shot(name: String, theme: String = "light", route: Route) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AnahiTheme(theme) { MainShell(app, SettingsState(onboarded = true, theme = theme, loggedIn = true, serverAi = true, email = "dahiana@ejemplo.com", serverUrl = "https://anahi.ejemplo.com"), initial = route) }
        }
        settle()
        rule.onRoot().captureRoboImage("../../docs/capturas/$name.png")
    }

    @Test fun inicio() = shot("01_inicio", route = Route.Home)
    @Test fun inicio_oscuro() = shot("02_inicio_oscuro", "dark", Route.Home)
    @Test fun entrenamiento() = shot("03_entrenamiento", route = Route.Training)
    @Test fun ejercicio_3d() = shot("04_ejercicio_3d", route = Route.Exercise("sentadilla_goblet"))
    @Test fun nutricion() = shot("05_nutricion", route = Route.Nutrition)
    @Test fun progreso() = shot("06_progreso", route = Route.Progress)
    @Test fun coach() = shot("07_coach", route = Route.Coach)
    @Test fun coach_oscuro() = shot("08_coach_oscuro", "dark", Route.Coach)
    @Test fun ajustes() = shot("09_ajustes", route = Route.Settings)
    @Test fun ejercicio_3d_oscuro() = shot("10_ejercicio_3d_oscuro", "dark", Route.Exercise("press_banca_mancuernas"))

    @Test fun bienvenida() {
        rule.mainClock.autoAdvance = false
        rule.setContent { AnahiTheme("light") { CompositionLocalProvider(LocalApp provides app) { OnboardingScreen() } } }
        settle()
        rule.onRoot().captureRoboImage("../../docs/capturas/00_bienvenida.png")
    }
}
