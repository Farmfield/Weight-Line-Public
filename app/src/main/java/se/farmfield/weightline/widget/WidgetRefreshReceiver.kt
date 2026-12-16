package se.farmfield.weightline.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Non-exported target for the widget's explicit refresh PendingIntent.
 * Keeps the exported AppWidgetProvider from accepting refresh broadcasts from other apps.
 */
class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            WidgetRefreshWorker.enqueue(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "se.farmfield.weightline.action.WIDGET_REFRESH"
    }
}
