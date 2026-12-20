package com.anahi.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.anahi.app.R

val Fraunces = FontFamily(Font(R.font.fraunces_regular, FontWeight.Normal), Font(R.font.fraunces_semibold, FontWeight.SemiBold))
val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal), Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold), Font(R.font.manrope_bold, FontWeight.Bold),
)

/** Colores de datos validados (CVD y contraste) — los mismos que la web. */
data class DataColors(val protein: Color, val carbs: Color, val fat: Color, val water: Color, val kcal: Color, val weight: Color)
private val DataLight = DataColors(Color(0xFFC0504D), Color(0xFFC98A1E), Color(0xFF2E8B6A), Color(0xFF2F74B5), Color(0xFFA4594A), Color(0xFF5F806B))
private val DataDark = DataColors(Color(0xFFE86A8A), Color(0xFFC9921E), Color(0xFF3BAA82), Color(0xFF5C9BE0), Color(0xFFE8A598), Color(0xFF9DBBA6))
val LocalDataColors = staticCompositionLocalOf { DataLight }
val LocalIsDark = staticCompositionLocalOf { false }

private val Light = lightColorScheme(
    primary = Color(0xFFA4594A), onPrimary = Color.White, primaryContainer = Color(0xFFF4DDD5), onPrimaryContainer = Color(0xFF4A1E15),
    secondary = Color(0xFF5F806B), onSecondary = Color.White, secondaryContainer = Color(0xFFDCE8DF), onSecondaryContainer = Color(0xFF1C3326),
    tertiary = Color(0xFFB98A45), tertiaryContainer = Color(0xFFF3E6CF), onTertiaryContainer = Color(0xFF3D2A0B),
    background = Color(0xFFFBF7F2), onBackground = Color(0xFF2B2622), surface = Color(0xFFFBF7F2), onSurface = Color(0xFF2B2622),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFF7F1EA),
    surfaceContainerHigh = Color(0xFFF3ECE4), surfaceContainerHighest = Color(0xFFEDE4DA), surfaceVariant = Color(0xFFF3ECE4),
    onSurfaceVariant = Color(0xFF6B625B), outline = Color(0xFFCFC3B6), outlineVariant = Color(0xFFE7DDD2), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFE8A598), onPrimary = Color(0xFF3A1710), primaryContainer = Color(0xFF5A2E25), onPrimaryContainer = Color(0xFFF9DCD3),
    secondary = Color(0xFF9DBBA6), onSecondary = Color(0xFF15281D), secondaryContainer = Color(0xFF2C3D33), onSecondaryContainer = Color(0xFFD5E6DA),
    tertiary = Color(0xFFDDB878), tertiaryContainer = Color(0xFF44371F), onTertiaryContainer = Color(0xFFF6E3C0),
    background = Color(0xFF161816), onBackground = Color(0xFFEDE6E0), surface = Color(0xFF161816), onSurface = Color(0xFFEDE6E0),
    surfaceContainerLowest = Color(0xFF111311), surfaceContainerLow = Color(0xFF1F2220), surfaceContainer = Color(0xFF222523),
    surfaceContainerHigh = Color(0xFF2A2E2B), surfaceContainerHighest = Color(0xFF333834), surfaceVariant = Color(0xFF2A2E2B),
    onSurfaceVariant = Color(0xFFB5ACA4), outline = Color(0xFF5A605B), outlineVariant = Color(0xFF343935), error = Color(0xFFF2B8B5),
)

private val base = Typography()
val AnahiType = Typography(
    displaySmall = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.Normal, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.Normal, fontSize = 23.sp, lineHeight = 29.sp),
    titleLarge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = base.titleMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontFamily = Manrope), bodyMedium = base.bodyMedium.copy(fontFamily = Manrope),
    bodySmall = base.bodySmall.copy(fontFamily = Manrope), labelLarge = base.labelLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold), labelSmall = base.labelSmall.copy(fontFamily = Manrope),
)

val AnahiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** theme: "system" | "light" | "dark" */
@Composable
fun AnahiTheme(theme: String = "system", content: @Composable () -> Unit) {
    val dark = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalDataColors provides if (dark) DataDark else DataLight, LocalIsDark provides dark) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AnahiType, shapes = AnahiShapes, content = content)
    }
}
