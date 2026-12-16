package se.farmfield.weightline.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object WidgetUpdater {
    private val mutex = Mutex()

    suspend fun updateAll(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, WeightWidgetProvider::class.java))
            if (ids.isEmpty()) return@withLock
            val snapshot = runCatching { WidgetSnapshotBuilder.build(appContext) }.getOrNull()
            ids.forEach { id ->
                val views = if (snapshot == null) {
                    WidgetRenderer.compactPlaceholder(appContext)
                } else {
                    WidgetRenderer.build(
                        context = appContext,
                        snapshot = snapshot,
                        expanded = isExpanded(manager, id),
                        appWidgetId = id,
                    )
                }
                manager.updateAppWidget(id, views)
            }
        }
    }

    private fun isExpanded(manager: AppWidgetManager, id: Int): Boolean {
        val options = manager.getAppWidgetOptions(id)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return maxHeight >= 330 || minHeight >= 330
    }
}
