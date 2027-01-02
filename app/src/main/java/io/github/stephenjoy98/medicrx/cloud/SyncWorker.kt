package io.github.stephenjoy98.medicrx.cloud

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.stephenjoy98.common.drive.DriveProblem
import io.github.stephenjoy98.medicrx.data.Prefs
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Automatic backup: on the schedule chosen on the Backup page, soon after something changed, and when the app opens (unless
 * one ran in the last few minutes). Only what changed is sent.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!wanted(applicationContext)) return Result.success()
        return try {
            val dueAfter = inputData.getLong(KEY_DUE_AFTER, Prefs.backupEveryHours.value * 3_600_000L * 9 / 10)
            if (System.currentTimeMillis() - Prefs.lastBackup.value >= dueAfter) Backup.backUp(applicationContext)
            // It may have started the move.
            Backup.drive.awaitMove()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveProblem) {
            // Storage full, Drive not allowed or not set up: trying again doesn't mend it. The Backup page says why.
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val KEY_DUE_AFTER = "due_after"
        private const val APP_OPEN_GAP_MS = 5 * 60_000L
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        private fun wanted(context: Context) = Prefs.autoBackup.value && FirebaseGate.isConfigured(context) && FirebaseGate.auth.currentUser != null

        /** (Re)schedules the periodic backup at the chosen frequency; call again after changing it. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(Prefs.backupEveryHours.value.toLong(), TimeUnit.HOURS).setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Backs up once there's a connection: on opening the app, or ([changed]) a little after something changed. */
        fun runNow(context: Context, changed: Boolean = false) {
            if (!wanted(context)) return
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_DUE_AFTER to if (changed) 0L else APP_OPEN_GAP_MS))
                .apply { if (changed) setInitialDelay(20, TimeUnit.SECONDS) }
                .build()
            // Opening the app mustn't take the place of a change that's still waiting to be sent.
            WorkManager.getInstance(context).enqueueUniqueWork("backup-now", if (changed) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        }
    }
}
