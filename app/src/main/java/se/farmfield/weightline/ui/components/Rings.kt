package se.farmfield.weightline.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.theme.WeightlineTheme
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    strokeWidth: Dp = 9.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = WeightlineTheme.colors.track,
    content: @Composable () -> Unit = {},
) {
    val animated by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 500),
        label = "ring progress",
    )
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f + 1.dp.toPx()
            val arcSize = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            val startAngle = 120f
            val sweep = 300f

            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (progress != null && animated > 0f) {
                drawArc(
                    color = color,
                    startAngle = startAngle,
                    sweepAngle = sweep * animated,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                val radius = (arcSize.width / 2f)
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val angleRad = Math.toRadians((startAngle + sweep * animated).toDouble())
                val dot = Offset(
                    x = center.x + radius * cos(angleRad).toFloat(),
                    y = center.y + radius * sin(angleRad).toFloat(),
                )
                drawCircle(color = Color.White, radius = stroke * 0.32f, center = dot)
            }
        }
        content()
    }
}

@Composable
fun CalorieRing(
    consumed: Double?,
    target: Double,
    remaining: Double?,
    over: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 154.dp,
) {
    val colors = WeightlineTheme.colors
    val progress = if (consumed == null || target <= 0.0) null else (consumed / target).toFloat()
    val color = if (over) MaterialTheme.colorScheme.error else colors.calorie
    ProgressRing(
        progress = progress,
        modifier = modifier,
        size = size,
        strokeWidth = 11.dp,
        color = color,
        trackColor = colors.track,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (remaining == null) "—" else Fmt.number(kotlin.math.abs(remaining)),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = when {
                    remaining == null -> "Remaining"
                    remaining < 0 -> "kcal over goal"
                    else -> "Remaining"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun MacroRing(
    name: String,
    consumed: Double?,
    target: Double,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    icon: ImageVector? = null,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.size(5.dp))
            }
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(7.dp))
        val fraction = if (consumed == null || target <= 0.0) null else (consumed / target).toFloat()
        ProgressRing(
            progress = fraction,
            size = size,
            strokeWidth = 9.dp,
            color = color,
            trackColor = WeightlineTheme.colors.track,
        ) {
            Text(
                text = if (fraction == null) "—" else "${Fmt.number(fraction * 100.0)}%",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (consumed == null) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                        append("— / ${Fmt.macroGrams(target)}g")
                    }
                }
            } else {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
                        append("${Fmt.macroGrams(consumed)}g")
                    }
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                        append("/${Fmt.macroGrams(target)}g")
                    }
                }
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
