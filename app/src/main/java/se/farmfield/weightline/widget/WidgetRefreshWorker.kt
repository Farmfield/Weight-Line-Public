package se.farmfield.weightline.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import se.farmfield.weightline.WeightlineApplication
import se.farmfield.weightline.data.RefreshSummary
import se.farmfield.weightline.health.HealthConnectAccess
import java.time.LocalDate

/**
 * A manual widget refresh is a one-time expedited job. It deliberately is not periodic and does
 * not poll. Keeping it out of the broadcast receiver avoids the short BroadcastReceiver budget.
 */
class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val app = context as? WeightlineApplication ?: return Result.failure()
        val settingsRepository = app.container.settingsRepository

        if (!HealthConnectAccess.hasBackground(context)) {
            settingsRepository.updateRefreshMetadata(
                lastSuccessMs = null,
                message = "Background Health Connect access is off. Open Weight Line Public to refresh.",
                failed = true,
            )
            WidgetUpdater.updateAll(context)
            return Result.failure()
        }

        val result = try {
            app.container.healthRepository.refresh(background = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RefreshSummary(
                success = false,
                timestampMs = 0L,
                message = "Widget refresh failed: ${error.message ?: error::class.java.simpleName}",
            )
        }

        if (!result.success) {
            settingsRepository.updateRefreshMetadata(
                lastSuccessMs = null,
                message = result.message,
                failed = true,
            )
        } else {
            try {
                app.container.forecastSnapshotRepository.capture(
                    settings = settingsRepository.current(),
                    today = LocalDate.now(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Snapshot persistence must not fail the widget refresh.
            }
        }
        WidgetUpdater.updateAll(context)
        return if (result.success) Result.success() else Result.failure()
    }

    companion object {
        private const val UNIQUE_NAME = "weightline-widget-refresh"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
