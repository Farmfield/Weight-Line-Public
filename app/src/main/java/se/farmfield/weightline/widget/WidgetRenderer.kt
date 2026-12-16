package se.farmfield.weightline.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import se.farmfield.weightline.MainActivity
import se.farmfield.weightline.R
import se.farmfield.weightline.domain.OperatingMode
import se.farmfield.weightline.ui.Fmt
import kotlin.math.roundToInt

object WidgetRenderer {

    fun build(
        context: Context,
        snapshot: WidgetSnapshot,
        expanded: Boolean,
        appWidgetId: Int,
    ): RemoteViews {
        val layout = if (expanded) R.layout.widget_weightline else R.layout.widget_weightline_compact
        val views = RemoteViews(context.packageName, layout)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            2_000 + appWidgetId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, openPending)

        val refreshIntent = Intent(context, WidgetRefreshReceiver::class.java).apply {
            action = WidgetRefreshReceiver.ACTION_REFRESH
        }
        val refreshPending = PendingIntent.getBroadcast(
            context,
            1_000 + appWidgetId,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending)

        val showMeasuredOrConfiguredWeight =
            snapshot.currentWeightKg != null && (!snapshot.usingFallback || snapshot.lastSuccessMs > 0L)
        views.setTextViewText(
            R.id.widget_weight,
            if (showMeasuredOrConfiguredWeight) Fmt.number(snapshot.currentWeightKg, 1) else "—",
        )
        views.setTextViewText(
            R.id.widget_target,
            if (snapshot.operatingMode == OperatingMode.MAINTENANCE) {
                "Range ${Fmt.number(snapshot.maintenanceLowerKg, 1)}–${Fmt.number(snapshot.maintenanceUpperKg, 1)} kg"
            } else {
                "Target ${Fmt.kg(snapshot.targetWeightKg)}"
            },
        )
        views.setTextViewText(
            R.id.widget_calories,
            "${Fmt.number(snapshot.consumedKcal)} / ${Fmt.number(snapshot.intakeTargetKcal)} kcal",
        )
        views.setTextViewText(
            R.id.widget_deficit,
            snapshot.projectedDeficitKcal?.let { Fmt.kcal(it) } ?: "—",
        )
        views.setTextViewText(
            R.id.widget_split_label,
            if (expanded) {
                "Diet ${snapshot.dietaryDeficitAtGoalKcal?.let { Fmt.number(it) } ?: "—"} · Activity ${snapshot.exerciseKcal?.let { Fmt.number(it) } ?: "—"}"
            } else {
                "Projected · diet ${snapshot.dietaryDeficitAtGoalKcal?.let { Fmt.number(it) } ?: "—"} · activity ${snapshot.exerciseKcal?.let { Fmt.number(it) } ?: "—"}"
            },
        )
        views.setImageViewBitmap(
            R.id.widget_split,
            if (snapshot.exerciseKcal != null && (snapshot.dietaryDeficitAtGoalKcal ?: 0.0) > 0.0) {
                WidgetChartRenderer.splitBitmap(
                    context,
                    snapshot.dietaryDeficitAtGoalKcal,
                    snapshot.exerciseKcal,
                )
            } else {
                WidgetChartRenderer.splitBitmap(context, null, null)
            },
        )
        views.setTextViewText(R.id.widget_updated, updatedText(context, snapshot))

        if (!expanded) {
            views.setImageViewBitmap(
                R.id.widget_chart_compact,
                WidgetChartRenderer.forecastBitmap(
                    context = context,
                    history = snapshot.forecastHistory,
                    forecast = snapshot.forecast,
                    targetWeightKg = snapshot.targetWeightKg,
                    today = snapshot.today,
                ),
            )
        }

        if (expanded) {
            views.setTextViewText(
                R.id.widget_remaining,
                when {
                    snapshot.consumedKcal == null -> "No nutrition data"
                    snapshot.remainingKcal == null -> "Goal ${Fmt.kcal(snapshot.intakeTargetKcal)}"
                    snapshot.remainingKcal < 0 -> "Over goal by ${Fmt.number(kotlin.math.abs(snapshot.remainingKcal))} kcal"
                    else -> "Remaining ${Fmt.number(snapshot.remainingKcal)} kcal"
                },
            )
            views.setTextViewText(
                R.id.widget_diet_value,
                "Dietary ${snapshot.dietaryDeficitAtGoalKcal?.let { Fmt.kcal(it) } ?: "—"}",
            )
            views.setTextViewText(
                R.id.widget_exercise_value,
                "Activity ${snapshot.exerciseKcal?.let { Fmt.kcal(it) } ?: "—"}",
            )
            views.setTextViewText(
                R.id.widget_protein_value,
                macroText(snapshot.protein.value, snapshot.protein.target),
            )
            views.setTextViewText(
                R.id.widget_carbs_value,
                macroText(snapshot.carbs.value, snapshot.carbs.target),
            )
            views.setTextViewText(
                R.id.widget_fat_value,
                macroText(snapshot.fat.value, snapshot.fat.target),
            )
            views.setProgressBar(R.id.widget_protein_bar, 100, progress(snapshot.protein), false)
            views.setProgressBar(R.id.widget_carbs_bar, 100, progress(snapshot.carbs), false)
            views.setProgressBar(R.id.widget_fat_bar, 100, progress(snapshot.fat), false)
            views.setImageViewBitmap(
                R.id.widget_chart,
                WidgetChartRenderer.forecastBitmap(
                    context = context,
                    history = snapshot.forecastHistory,
                    forecast = snapshot.forecast,
                    targetWeightKg = snapshot.targetWeightKg,
                    today = snapshot.today,
                ),
            )
        }
        return views
    }

    fun compactPlaceholder(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_weightline_compact)
        views.setTextViewText(R.id.widget_weight, "—")
        views.setTextViewText(R.id.widget_target, "Open Weight Line Public to sync")
        views.setTextViewText(R.id.widget_calories, "— / — kcal")
        views.setTextViewText(R.id.widget_deficit, "—")
        views.setTextViewText(R.id.widget_split_label, "No local data yet")
        views.setTextViewText(R.id.widget_updated, "Not synced")
        return views
    }

    private fun macroText(value: Double?, target: Double): String =
        "${value?.let { Fmt.macroGrams(it) } ?: "—"} / ${Fmt.macroGrams(target)} g"

    private fun progress(macro: WidgetMacro): Int {
        val value = macro.value ?: return 0
        if (macro.target <= 0.0) return 0
        return ((value / macro.target) * 100.0).roundToInt().coerceIn(0, 100)
    }

    private fun updatedText(context: Context, snapshot: WidgetSnapshot): String {
        if (snapshot.lastSuccessMs <= 0L) return "Not synced - open " + context.getString(R.string.app_name)
        val base = Fmt.lastUpdated(snapshot.lastSuccessMs)
        val ageHours = (System.currentTimeMillis() - snapshot.lastSuccessMs) / 3_600_000.0
        return when {
            snapshot.usingFallback && !snapshot.hasBackgroundPermission ->
                "Manual fallback · $base · cached"
            snapshot.usingFallback -> "Manual fallback · $base"
            !snapshot.hasBackgroundPermission -> "$base · cached · background off"
            snapshot.lastRefreshFailed -> "$base · last refresh failed"
            ageHours > 6.0 -> "$base · cached"
            else -> base
        }
    }
}
