package se.farmfield.weightline.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import se.farmfield.weightline.domain.ThemePreference

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFE85B25),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1E13),
    onPrimaryContainer = Color(0xFFFFD9CC),
    secondary = Color(0xFF2DD9C8),
    onSecondary = Color(0xFF00302B),
    secondaryContainer = Color(0xFF103A35),
    onSecondaryContainer = Color(0xFFB9F5ED),
    tertiary = Color(0xFF2FB8F6),
    onTertiary = Color(0xFF032235),
    tertiaryContainer = Color(0xFF132F42),
    onTertiaryContainer = Color(0xFFC9E9FF),
    background = Color(0xFF090A0C),
    onBackground = Color(0xFFF4F5F7),
    surface = Color(0xFF17181B),
    onSurface = Color(0xFFF4F5F7),
    surfaceVariant = Color(0xFF232529),
    onSurfaceVariant = Color(0xFFA5A8AE),
    outline = Color(0xFF414349),
    outlineVariant = Color(0xFF2B2D32),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF310B0B),
    errorContainer = Color(0xFF451C1C),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFC94A18),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1D5),
    onPrimaryContainer = Color(0xFF3A1406),
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9EFEC),
    onSecondaryContainer = Color(0xFF063A35),
    tertiary = Color(0xFF35648C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD7E9F8),
    onTertiaryContainer = Color(0xFF08243B),
    background = Color(0xFFF4F5F6),
    onBackground = Color(0xFF141719),
    surface = Color(0xFFFDFDFD),
    onSurface = Color(0xFF141719),
    surfaceVariant = Color(0xFFEDF0F1),
    onSurfaceVariant = Color(0xFF566167),
    outline = Color(0xFFCBD2D5),
    outlineVariant = Color(0xFFE2E6E8),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E1),
    onErrorContainer = Color(0xFF5C0D0D),
)

private val WeightlineTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 56.sp, lineHeight = 58.sp, letterSpacing = (-1.6).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 42.sp, lineHeight = 44.sp, letterSpacing = (-1.1).sp),
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 34.sp, lineHeight = 36.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.35).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 23.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.4.sp),
)

private val WeightlineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun WeightlineTheme(
    preference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (preference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalWeightlineColors provides if (dark) DarkExtraColors else LightExtraColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = WeightlineTypography,
            shapes = WeightlineShapes,
            content = content,
        )
    }
}

object WeightlineTheme {
    val colors: WeightlineExtraColors
        @Composable get() = LocalWeightlineColors.current
}
