package se.farmfield.weightline.ui

import android.content.Context
import android.content.pm.PackageManager
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Fmt {
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val sourceLabels = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun number(value: Double?, decimals: Int = 0): String {
        if (value == null || !value.isFinite()) return "—"
        val format = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }
        return format.format(value)
    }

    fun kcal(value: Double?): String = if (value == null) "—" else "${number(value)} kcal"

    fun kcalValue(value: Double?): String = if (value == null) "—" else number(value)

    fun kg(value: Double?, decimals: Int = 1): String =
        if (value == null) "—" else "${number(value, decimals)} kg"

    fun kgValue(value: Double?, decimals: Int = 1): String = number(value, decimals)

    fun grams(value: Double?): String = if (value == null) "—" else "${number(value, 0)} g"

    /** Preserve a meaningful half-gram target such as 172.5 g without adding noise elsewhere. */
    fun macroGrams(value: Double?): String {
        if (value == null) return "—"
        val decimals = if (kotlin.math.abs(value - kotlin.math.round(value)) < 0.05) 0 else 1
        return number(value, decimals)
    }

    fun gramsValue(value: Double?, decimals: Int = 0): String =
        if (value == null) "—" else number(value, decimals)

    fun signedKcal(value: Double?): String {
        if (value == null) return "—"
        val sign = if (value > 0) "+" else if (value < 0) "−" else ""
        return "$sign${number(abs(value))} kcal"
    }

    fun signedKg(value: Double?, decimals: Int = 1): String {
        if (value == null) return "—"
        val sign = if (value > 0) "+" else if (value < 0) "−" else ""
        return "$sign${number(abs(value), decimals)} kg"
    }

    fun signedKgPerWeek(value: Double?, decimals: Int = 1): String =
        if (value == null) "—" else "${signedKg(value, decimals)}/wk"

    fun signedPercent(value: Double?, decimals: Int = 0): String {
        if (value == null) return "—"
        val sign = if (value > 0) "+" else if (value < 0) "−" else ""
        return "$sign${number(abs(value), decimals)}%"
    }

    fun date(date: LocalDate?): String = date?.format(dayMonth) ?: "—"

    fun fullDate(date: LocalDate?): String = date?.format(weekdayDayMonth) ?: "—"

    fun time(instant: Instant?): String =
        instant?.atZone(ZoneId.systemDefault())?.format(timeFormatter) ?: "—"

    fun timeNow(): LocalTime = LocalTime.now()

    fun relativeTime(instant: Instant?, now: Instant = Instant.now()): String {
        if (instant == null) return "never"
        val minutes = java.time.Duration.between(instant, now).toMinutes()
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            else -> "${minutes / (24 * 60)} d ago"
        }
    }

    fun lastUpdated(epochMs: Long): String {
        if (epochMs <= 0L) return "Never updated"
        val instant = Instant.ofEpochMilli(epochMs)
        val dateTime = instant.atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        return if (dateTime.toLocalDate() == today) {
            "Updated ${dateTime.format(timeFormatter)}"
        } else {
            "Updated ${dateTime.format(dayMonth)} ${dateTime.format(timeFormatter)}"
        }
    }

    fun duration(minutes: Double?): String {
        if (minutes == null || minutes <= 0) return "—"
        val rounded = minutes.toInt()
        return if (rounded >= 60) "${rounded / 60} h ${rounded % 60} min" else "$rounded min"
    }

    fun distance(km: Double?): String = if (km == null) "—" else "${number(km, 2)} km"

    fun steps(value: Long?): String = if (value == null) "—" else number(value.toDouble())

    fun correctionPercent(value: Double): String = "${number(value * 100.0)}%"

    fun sourceLabel(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Unknown source"
        if (packageName == "android" || packageName.contains("healthconnect.phone")) return "This phone"
        val known = when (packageName) {
            "com.huami.watch.hmwatchmanager" -> "Zepp"
            "se.farmfield.healthbridge.public" -> "Health Bridge Public"
            "com.google.android.apps.fitness" -> "Fit"
            "com.google.android.apps.healthdata" -> "Health Connect"
            "com.samsung.android.app.shealth" -> "Samsung Health"
            "com.garmin.android.apps.connectmobile" -> "Garmin"
            "com.fitbit.FitbitMobile" -> "Fitbit"
            else -> null
        }
        if (known != null) return known
        sourceLabels[packageName]?.let { return it }
        val label = runCatching {
            val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(packageName, 0)
            }
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrNull() ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        sourceLabels[packageName] = label
        return label
    }

    fun initials(packageName: String): String =
        packageName.substringAfterLast('.').take(2).uppercase(Locale.getDefault())
}
