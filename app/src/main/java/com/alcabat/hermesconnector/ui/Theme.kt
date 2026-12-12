package com.alcabat.hermesconnector.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import com.alcabat.hermesconnector.data.AppSettings
import com.alcabat.hermesconnector.data.ThemeMode
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.R

/*
 * Thème « Portal », repris de la nouvelle interface Hermes Desktop
 * (apps/desktop/src/themes/portal.ts et app/redesign/tokens de hermes-agent) :
 * canevas marine #07071a / gris clair #f2f2f2, bleu Hermes #0000f2 (#8585ff en sombre),
 * Mona Sans pour le texte, Oswald pour les titres « marque », rayons courts.
 */

@OptIn(ExperimentalTextApi::class)
private fun mona(w: Int) = Font(
    R.font.mona_sans, FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

@OptIn(ExperimentalTextApi::class)
private fun oswald(w: Int) = Font(
    R.font.oswald, FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

val MonaSans = FontFamily(mona(400), mona(500), mona(600), mona(700))
val Oswald = FontFamily(oswald(400), oswald(500), oswald(600))

/** Couleurs propres au design Hermes qui n'ont pas d'équivalent Material. */
@Immutable
data class HermesColors(
    val canvas: Color,
    val sidebar: Color,
    val card: Color,
    val composer: Color,
    val ctaFill: Color,
    val ctaInk: Color,
    val userBubble: Color,
    val fill: Color,
    val border: Color,
    val dash: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val brand: Color,
    val brandInk: Color,
    val brandSelected: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
)

private val DarkHermes = HermesColors(
    canvas = Color(0xFF07071A),
    sidebar = Color(0xFF0A0A1A),
    card = Color(0xFF131325),
    composer = Color(0xFF151530),
    ctaFill = Color(0xE6F2F2F2),
    ctaInk = Color(0xFF151530),
    userBubble = Color(0xFF131325),
    fill = Color(0x0DF2F2F2),
    border = Color(0xFF29292F),
    dash = Color(0x1AF2F2F2),
    textSecondary = Color(0xB3F2F2F2),
    textTertiary = Color(0xA3F2F2F2),
    brand = Color(0xFF0000F2),
    brandInk = Color(0xFF8585FF),
    brandSelected = Color(0x400000F2),
    success = Color(0xFF3FD68A),
    warning = Color(0xFFDDD61C),
    danger = Color(0xFFF0949E),
)

private val LightHermes = HermesColors(
    canvas = Color(0xFFF2F2F2),
    sidebar = Color(0xFFEEEEEE),
    card = Color(0xFFFAFAFA),
    composer = Color(0xFFFFFFFF),
    ctaFill = Color(0xE6171719),
    ctaInk = Color(0xFFFFFFFF),
    userBubble = Color(0xFFE5E5E5),
    fill = Color(0x08171719),
    border = Color(0xFFD8D8D8),
    dash = Color(0x0D171719),
    textSecondary = Color(0xB3171719),
    textTertiary = Color(0xA3171719),
    brand = Color(0xFF0000F2),
    brandInk = Color(0xFF0000F2),
    brandSelected = Color(0x400000F2),
    success = Color(0xFF086B36),
    warning = Color(0xFF666000),
    danger = Color(0xFFB3293D),
)

internal val Dark = darkColorScheme(
    primary = Color(0xFF8585FF), onPrimary = Color(0xFF0E0E10),
    primaryContainer = Color(0xFF1E1E5C), onPrimaryContainer = Color(0xFFE0E0FF),
    secondary = Color(0xFFA1A1AB), onSecondary = Color(0xFF0E0E10),
    secondaryContainer = Color(0xFF202024), onSecondaryContainer = Color(0xFFF2F2F2),
    tertiary = Color(0xFF8585FF), tertiaryContainer = Color(0xFF16163A), onTertiaryContainer = Color(0xFFF2F2F2),
    background = Color(0xFF07071A), onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF07071A), onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF14142A), onSurfaceVariant = Color(0xFFA1A1AB),
    surfaceContainerLowest = Color(0xFF05050F), surfaceContainerLow = Color(0xFF0A0A1A),
    surfaceContainer = Color(0xFF0D0D1E), surfaceContainerHigh = Color(0xFF131325),
    surfaceContainerHighest = Color(0xFF1C1C30),
    outline = Color(0xFF383840), outlineVariant = Color(0xFF29292F),
    error = Color(0xFFF0949E), onError = Color(0xFF0E0E10),
    errorContainer = Color(0xFF3A1320), onErrorContainer = Color(0xFFFFD9DD),
    inverseSurface = Color(0xFFF2F2F2), inverseOnSurface = Color(0xFF171719),
)

internal val Light = lightColorScheme(
    primary = Color(0xFF0000F2), onPrimary = Color(0xFFF2F2F2),
    primaryContainer = Color(0xFFDCDCFF), onPrimaryContainer = Color(0xFF00006E),
    secondary = Color(0xFF62626B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5E5), onSecondaryContainer = Color(0xFF303037),
    tertiary = Color(0xFF0000F2), tertiaryContainer = Color(0xFFE6E6FF), onTertiaryContainer = Color(0xFF171719),
    background = Color(0xFFF2F2F2), onBackground = Color(0xFF171719),
    surface = Color(0xFFF2F2F2), onSurface = Color(0xFF171719),
    surfaceVariant = Color(0xFFE8E8E8), onSurfaceVariant = Color(0xFF62626B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF5F5F5), surfaceContainerHigh = Color(0xFFFAFAFA),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color(0xFFC5C5C5), outlineVariant = Color(0xFFD8D8D8),
    error = Color(0xFFB3293D), onError = Color.White,
    errorContainer = Color(0xFFFBE3E6), onErrorContainer = Color(0xFF5C0F1A),
)

private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.body() = copy(fontFamily = MonaSans, letterSpacing = 0.sp)
    fun TextStyle.display() = copy(fontFamily = Oswald, fontWeight = FontWeight.Medium, letterSpacing = 0.01.em)
    return Typography(
        displayLarge = base.displayLarge.display(),
        displayMedium = base.displayMedium.display(),
        displaySmall = base.displaySmall.display(),
        headlineLarge = base.headlineLarge.display(),
        headlineMedium = base.headlineMedium.display(),
        headlineSmall = base.headlineSmall.display(),
        titleLarge = base.titleLarge.copy(fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 20.sp),
        titleMedium = base.titleMedium.body().copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        titleSmall = base.titleSmall.body().copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        bodyLarge = base.bodyLarge.body().copy(fontSize = 15.sp, lineHeight = 24.sp),
        bodyMedium = base.bodyMedium.body().copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = base.bodySmall.body().copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = base.labelLarge.body().copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
        labelMedium = base.labelMedium.body().copy(fontWeight = FontWeight.Medium, fontSize = 12.sp),
        labelSmall = base.labelSmall.body().copy(fontWeight = FontWeight.Medium, fontSize = 11.sp),
    )
}

private val PortalShapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(15.dp),
)

val LocalHermesColors = staticCompositionLocalOf { DarkHermes }

/** Accès raccourci : `Hermes.colors.canvas`. */
object Hermes {
    val colors: HermesColors
        @Composable get() = LocalHermesColors.current
}

/** Préférences d'affichage accessibles partout dans l'interface. */
val LocalAppSettings = staticCompositionLocalOf { AppSettings() }

@Composable
fun HermesTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalHermesColors provides if (dark) DarkHermes else LightHermes,
        LocalAppSettings provides settings,
        // Taille de l'interface (tout) et du texte (en plus du réglage du téléphone).
        LocalDensity provides Density(d.density * settings.uiScale, d.fontScale * settings.textScale),
    ) {
        val scheme = if (dark) Dark else Light
        MaterialTheme(colorScheme = scheme, typography = typography(), shapes = PortalShapes) {
            // Couleur de texte par défaut hors des Surface (fonds personnalisés) : sinon noir sur marine.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}
