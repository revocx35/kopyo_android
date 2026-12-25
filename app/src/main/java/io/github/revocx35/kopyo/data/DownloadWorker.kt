package io.github.revocx35.kopyo.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.revocx35.kopyo.KopyoApp
import io.github.revocx35.kopyo.MainActivity
import io.github.revocx35.kopyo.R
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Download
import io.github.revocx35.kopyo.core.DownloadState
import io.github.revocx35.kopyo.core.Say
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs [io.github.revocx35.kopyo.core.Downloads.run] while there is a network of the right kind, also in the background. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val graph get() = (applicationContext as KopyoApp).graph

    override suspend fun doWork(): Result {
        val client = graph.client.value ?: return Result.failure()
        val owner = graph.downloads.owner
        if (owner.isEmpty() || graph.me.value == null) return Result.failure()
        // Android may refuse this when the app is not on screen. Then it is an ordinary job of ten minutes at a time.
        try { setForeground(getForegroundInfo()) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return try {
            coroutineScope {
                val tell = launch { while (true) { delay(1500); runCatching { notifications(applicationContext).notify(ID, notification()) } } }
                try { withContext(Dispatchers.IO) { graph.downloads.run(client, owner) } } finally { tell.cancel() }
            }
            if (graph.downloads.hasWork) Result.retry() else Result.success()
        } catch (e: ApiException) {
            // without a sign-in there is nothing to try; signing in starts this again
            if (e.code == 401 || e.code < 0) Result.failure() else Result.retry()
        } catch (_: IOException) {
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo() = ForegroundInfo(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun notification() = graph.downloads.items.value.filter { it.active }.let { all ->
        val now = all.firstOrNull { it.state == DownloadState.Fetching } ?: all.firstOrNull { it.state == DownloadState.Converting } ?: all.firstOrNull()
        val open = PendingIntent.getActivity(applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.DOWNLOADS, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_notification).setOngoing(true).setSilent(true)
            .setOnlyAlertOnce(true).setContentIntent(open).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentTitle(now?.let { name(it) } ?: "Downloads")
            .setContentText(now?.let { line(it) + if (all.size > 1) ". ${all.size - 1} more waiting" else "" })
            .apply { if (now != null) { val p = share(now); setProgress(1000, (p * 1000).toInt(), p <= 0) } }
            .build()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "downloads"
        private const val WORK = "downloads"

        private fun notifications(c: Context): NotificationManager = c.getSystemService(NotificationManager::class.java).also {
            it.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }

        /**
         * There is something to do. What runs already sees it by itself, and one more run follows in case it was just leaving.
         * [anew]: the kind of network changed, so what runs is cut off and goes on where it was.
         */
        fun enqueue(graph: AppGraph, anew: Boolean = false) {
            notifications(graph.context)
            val net = if (graph.prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            WorkManager.getInstance(graph.context).enqueueUniqueWork(WORK, if (graph.downloads.busy && !anew) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(net).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS).build())
        }

        fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(WORK) }

        fun name(d: Download) = if (d.isShow) "${d.title}, ${Say.code(d.season, d.episode)}" else d.title

        /** How far one is, from 0 to 1. */
        fun share(d: Download): Float = when (d.state) {
            DownloadState.Done -> 1f
            DownloadState.Converting -> d.part.toFloat()
            else -> if (d.size > 0) (d.have.toDouble() / d.size).toFloat().coerceIn(0f, 1f) else 0f
        }

        fun line(d: Download): String = when (d.state) {
            DownloadState.Waiting -> if (d.part >= 1) "Next in line" else "Waiting for the server"
            DownloadState.Converting -> "The server is making it smaller, ${(d.part * 100).toInt()}%"
            DownloadState.Fetching -> "${Say.size(d.have)} of ${Say.size(d.size)}"
            DownloadState.Paused -> "Paused"
            DownloadState.Failed -> d.error
            DownloadState.Done -> listOf(Say.size(d.size), if (d.height == 0) "Original" else "${d.height}p").joinToString(", ")
        }
    }
}
