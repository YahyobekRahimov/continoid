package dev.continoid.android.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.dp

private val LightScheme = lightColorScheme(
    primary = Color(0xFF155E9C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4FF), onPrimaryContainer = Color(0xFF00345F),
    secondary = Color(0xFF526070), secondaryContainer = Color(0xFFD9E4F6),
    onSecondaryContainer = Color(0xFF263849),
    tertiary = Color(0xFF675087), tertiaryContainer = Color(0xFFECDCFF),
    onTertiaryContainer = Color(0xFF49356A),
    surface = Color(0xFFF8F9FF), background = Color(0xFFF8F9FF),
    onSurface = Color(0xFF191C20), onBackground = Color(0xFF191C20),
    onSurfaceVariant = Color(0xFF42474E), surfaceVariant = Color(0xFFE0E3EB),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEDF4), surfaceContainerHigh = Color(0xFFE6E8EF),
    surfaceContainerHighest = Color(0xFFE0E3EB), outline = Color(0xFF72777F),
    outlineVariant = Color(0xFFC2C7CF), inversePrimary = Color(0xFFA3C9FF),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFA3C9FF), onPrimary = Color(0xFF00315B),
    primaryContainer = Color(0xFF004881), onPrimaryContainer = Color(0xFFD3E4FF),
    secondary = Color(0xFFBDC8DA), onSecondary = Color(0xFF263141),
    secondaryContainer = Color(0xFF39485A), onSecondaryContainer = Color(0xFFD9E4F6),
    tertiary = Color(0xFFD2B9F6), tertiaryContainer = Color(0xFF503970),
    onTertiaryContainer = Color(0xFFECDCFF),
    surface = Color(0xFF111418), background = Color(0xFF111418),
    onSurface = Color(0xFFE1E2E8), onBackground = Color(0xFFE1E2E8),
    onSurfaceVariant = Color(0xFFC2C7CF), surfaceVariant = Color(0xFF42474E),
    surfaceContainerLowest = Color(0xFF0C0E12), surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024), surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF32353A), outline = Color(0xFF8C9199),
    outlineVariant = Color(0xFF42474E), inversePrimary = Color(0xFF155E9C),
)

/** The same Material roles are available to Compose, widgets and Android views. */
class ContinoidColors(val scheme: ColorScheme, dark: Boolean) {
    val background = scheme.surface
    val surface1 = scheme.surfaceContainerLow
    val surface2 = scheme.surfaceContainer
    val surface3 = scheme.surfaceContainerHigh
    val surface4 = scheme.surfaceContainerHighest
    val onSurface = scheme.onSurface
    val onSurfaceVariant = scheme.onSurfaceVariant
    val outline = scheme.outline
    val outlineVariant = scheme.outlineVariant
    val primary = scheme.primary
    val onPrimary = scheme.onPrimary
    val warn = scheme.error
    val tintBlue = scheme.primaryContainer
    val onTintBlue = scheme.onPrimaryContainer
    val tintPurple = scheme.tertiaryContainer
    val onTintPurple = scheme.onTertiaryContainer
    val composer = scheme.surfaceContainer
    // A successful connection has the same meaning across wallpaper palettes.
    val good = if (dark) Color(0xFF83DBB2) else Color(0xFF006B48)
    val tintGreen = if (dark) Color(0xFF104D39) else Color(0xFFC2F2DA)
    val onTintGreen = if (dark) Color(0xFFAEF4D1) else Color(0xFF005138)
}

val LightContinoidColors = ContinoidColors(LightScheme, false)
val DarkContinoidColors = ContinoidColors(DarkScheme, true)

internal fun appColors(context: Context, dark: Boolean): ContinoidColors {
    if (Build.VERSION.SDK_INT < 31) return if (dark) DarkContinoidColors else LightContinoidColors
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return ContinoidColors(scheme, dark)
}

private val LocalContinoidColors = staticCompositionLocalOf { LightContinoidColors }

object ContinoidTheme {
    val colors: ContinoidColors
        @Composable @ReadOnlyComposable get() = LocalContinoidColors.current
}

@Composable
@ReadOnlyComposable
internal fun hyphenatesWords(): Boolean = LocalConfiguration.current.locales[0]?.language == "ru"

private fun typography(hyphenate: Boolean): Typography {
    val base = Typography()
    if (!hyphenate) return base
    fun TextStyle.wrap() = copy(hyphens = Hyphens.Auto)
    return base.copy(
        headlineSmall = base.headlineSmall.wrap(), headlineMedium = base.headlineMedium.wrap(),
        titleLarge = base.titleLarge.wrap(), titleMedium = base.titleMedium.wrap(), titleSmall = base.titleSmall.wrap(),
        bodyLarge = base.bodyLarge.wrap(), bodyMedium = base.bodyMedium.wrap(), bodySmall = base.bodySmall.wrap(),
        labelLarge = base.labelLarge.wrap(), labelMedium = base.labelMedium.wrap(), labelSmall = base.labelSmall.wrap(),
    )
}

object ContinoidType {
    val brand @Composable @ReadOnlyComposable get() = MaterialTheme.typography.headlineSmall
    val pageTitle @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleLarge
    val deviceName @Composable @ReadOnlyComposable get() = MaterialTheme.typography.headlineSmall
    val cardTitle @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleLarge
    val brandSub @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelSmall
    val section @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleSmall
    val listHeader @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleSmall
    val rowTitle @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleMedium
    val itemTitle @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleSmall
    val itemBody @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyMedium
    val small @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodySmall
    val smallStrong @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelMedium
    val tiny @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelSmall
    val tinyLabel @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodySmall
    val label @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelLarge
    val chip @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelLarge
    val button @Composable @ReadOnlyComposable get() = MaterialTheme.typography.labelLarge
    val field @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyLarge
    val bodyText @Composable @ReadOnlyComposable get() = MaterialTheme.typography.bodyMedium
}

@Composable
fun ContinoidTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colors = remember(context, configuration, dark) { appColors(context, dark) }
    val hyphenate = hyphenatesWords()
    MaterialTheme(
        colorScheme = colors.scheme,
        typography = remember(hyphenate) { typography(hyphenate) },
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
    ) {
        CompositionLocalProvider(
            LocalContinoidColors provides colors,
            LocalContentColor provides colors.onSurface,
            content = content,
        )
    }
}

@Composable
fun ScreenBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), content = content)
}
