package se.farmfield.weightline.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Grain
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.components.MacroRing
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.theme.WeightlineTheme
import java.time.LocalDate

@Composable
fun MealLogScreen(
    state: AppUiState,
    onBack: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val meals = state.todayMeals
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 10.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MealLogHeader(day = state.today.day, onBack = onBack)
            }

            if (meals.isEmpty()) {
                item {
                    SectionCard(
                        title = "No meals logged for this day",
                        subtitle = "Nothing has been synced from Health Connect yet.",
                    ) {
                        Text(
                            text = "Meals logged in Zepp or another Health Connect app will appear " +
                                "here after Weight Line Public refreshes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item { MealTotalsCard(meals, settings = state.settings) }

                items(meals, key = { it.recordId }) { meal ->
                    MealCard(meal = meal, settings = state.settings, context = context)
                }

                item {
                    Text(
                        text = "Read-only from Health Connect. Weight Line Public never edits or uploads meals.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 4.dp),
                    )
                }
            }

            item {
                HealthBridgeShortcut()
            }
        }
    }
}

@Composable
private fun HealthBridgeShortcut() {
    val context = LocalContext.current
    val directEditor = remember(context) {
        Intent("se.farmfield.healthbridge.action.EDIT_FOOD")
            .setPackage("se.farmfield.healthbridge.public")
            .resolveActivity(context.packageManager) != null
    }
    val launchIntent = remember(context, directEditor) {
        if (directEditor) {
            Intent("se.farmfield.healthbridge.action.EDIT_FOOD")
                .setPackage("se.farmfield.healthbridge.public")
        } else {
            context.packageManager.getLaunchIntentForPackage("se.farmfield.healthbridge.public")
        }
    }
    if (launchIntent == null) return

    SectionCard(
        title = "Food editor",
        subtitle = "Health Bridge Public owns the editable food list.",
    ) {
        OutlinedButton(
            onClick = { context.startActivity(launchIntent) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (directEditor) "Open food editor" else "Open Health Bridge Public")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (directEditor) {
                "Opens Health Bridge Public's editable food list directly."
            } else {
                "This Health Bridge Public version does not expose the food editor. It opens on its home page instead; tap Edit food lists there."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MealLogHeader(day: LocalDate, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "MEAL LOG",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = Fmt.fullDate(day).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MealTotalsCard(
    meals: List<NutritionEntry>,
    settings: AppSettings,
) {
    val colors = WeightlineTheme.colors
    val totalKcal = meals.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum()
    val protein = meals.mapNotNull { it.proteinG }.takeIf { it.isNotEmpty() }?.sum()
    val carbs = meals.mapNotNull { it.carbsG }.takeIf { it.isNotEmpty() }?.sum()
    val fat = meals.mapNotNull { it.fatG }.takeIf { it.isNotEmpty() }?.sum()
    val partial = meals.any {
        it.kcal == null || it.proteinG == null || it.carbsG == null || it.fatG == null
    }

    SectionCard(
        title = "Today's total",
        subtitle = "${meals.size} ${if (meals.size == 1) "meal" else "meals"}",
    ) {
        Text(
            text = Fmt.kcal(totalKcal),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MacroRing(
                name = "Carbs",
                consumed = carbs,
                target = settings.carbsTargetG,
                color = colors.carbs,
                size = 86.dp,
                icon = Icons.Outlined.Grain,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Protein",
                consumed = protein,
                target = settings.proteinTargetG,
                color = colors.protein,
                size = 86.dp,
                icon = Icons.Outlined.Eco,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Fat",
                consumed = fat,
                target = settings.fatTargetG,
                color = colors.fat,
                size = 86.dp,
                icon = Icons.Outlined.LocalFireDepartment,
                modifier = Modifier.weight(1f),
            )
        }
        if (partial) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Totals only include values that are present.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MealCard(
    meal: NutritionEntry,
    settings: AppSettings,
    context: Context,
) {
    val colors = WeightlineTheme.colors
    val typeLabel = mealTypeLabel(meal.mealType)
    val title = meal.mealName?.takeIf { it.isNotBlank() } ?: typeLabel ?: "Meal"
    val subtitle = listOfNotNull(
        Fmt.time(meal.time),
        typeLabel?.takeIf { it != title },
        Fmt.sourceLabel(context, meal.source),
    ).joinToString("  ·  ")

    SectionCard(
        title = title,
        subtitle = subtitle,
        action = {
            Text(
                text = Fmt.kcal(meal.kcal),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MacroRing(
                name = "Carbs",
                consumed = meal.carbsG,
                target = settings.carbsTargetG,
                color = colors.carbs,
                size = 78.dp,
                icon = Icons.Outlined.Grain,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Protein",
                consumed = meal.proteinG,
                target = settings.proteinTargetG,
                color = colors.protein,
                size = 78.dp,
                icon = Icons.Outlined.Eco,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Fat",
                consumed = meal.fatG,
                target = settings.fatTargetG,
                color = colors.fat,
                size = 78.dp,
                icon = Icons.Outlined.LocalFireDepartment,
                modifier = Modifier.weight(1f),
            )
        }
        meal.fiberG?.let { fiber ->
            Spacer(Modifier.height(9.dp))
            Text(
                text = "Fiber ${Fmt.macroGrams(fiber)} g",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun mealTypeLabel(type: Int?): String? = when (type) {
    1 -> "Breakfast"
    2 -> "Lunch"
    3 -> "Dinner"
    4 -> "Snack"
    else -> null
}
