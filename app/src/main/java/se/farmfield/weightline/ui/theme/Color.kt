package se.farmfield.weightline.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class WeightlineExtraColors(
    val calorie: Color,
    val calorieSoft: Color,
    val exercise: Color,
    val protein: Color,
    val proteinSoft: Color,
    val carbs: Color,
    val carbsSoft: Color,
    val fat: Color,
    val fatSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val positive: Color,
    val negative: Color,
    val chartLine: Color,
    val chartLineMuted: Color,
    val surfaceRaised: Color,
    val track: Color,
)

val DarkExtraColors = WeightlineExtraColors(
    calorie = Color(0xFF2DD9C8),
    calorieSoft = Color(0xFF103A35),
    exercise = Color(0xFFF5A62A),
    protein = Color(0xFFB18CFF),
    proteinSoft = Color(0xFF2A2145),
    carbs = Color(0xFF2FB8F6),
    carbsSoft = Color(0xFF102E3F),
    fat = Color(0xFFF5A62A),
    fatSoft = Color(0xFF3B2718),
    warning = Color(0xFFF5A62A),
    warningSoft = Color(0xFF3A2D10),
    positive = Color(0xFF2DD9C8),
    negative = Color(0xFFFF6B6B),
    chartLine = Color(0xFFF4F5F7),
    chartLineMuted = Color(0xFF8E9198),
    surfaceRaised = Color(0xFF232529),
    track = Color(0xFF2A2C30),
)

val LightExtraColors = WeightlineExtraColors(
    calorie = Color(0xFF0F766E),
    calorieSoft = Color(0xFFD5F3EF),
    exercise = Color(0xFF059669),
    protein = Color(0xFF7C3AED),
    proteinSoft = Color(0xFFEDE6FF),
    carbs = Color(0xFF0284C7),
    carbsSoft = Color(0xFFDFF3FE),
    fat = Color(0xFFEA580C),
    fatSoft = Color(0xFFFFEAD9),
    warning = Color(0xFFB45309),
    warningSoft = Color(0xFFFEF1D6),
    positive = Color(0xFF047857),
    negative = Color(0xFFDC2626),
    chartLine = Color(0xFF1D2428),
    chartLineMuted = Color(0xFF748086),
    surfaceRaised = Color(0xFFF0F2F3),
    track = Color(0xFFE4E8EA),
)

val LocalWeightlineColors = staticCompositionLocalOf { DarkExtraColors }
