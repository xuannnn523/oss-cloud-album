package com.xuan.osscloudalbum.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xuan.osscloudalbum.MainActivity
import com.xuan.osscloudalbum.OssCloudAlbumApp
import com.xuan.osscloudalbum.data.prefs.OssConfig
import java.util.concurrent.TimeUnit

class AlbumSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        ensureNotificationChannel(applicationContext)

        try {
            setForeground(
                createForegroundInfo(
                    title = "OSS云相册正在准备同步",
                    text = "正在扫描手机相册与阿里云 OSS 状态…",
                    progress = 0,
                    max = 100,
                )
            )
        } catch (_: Exception) {
            // In rare background start cases if foreground quota is restricted, continue gracefully
        }

        val app = applicationContext as OssCloudAlbumApp
        val busManualPair = SyncStateBus.consumePendingManualSelection()
        val inputProfileId = inputData.getString(KEY_TARGET_PROFILE_ID)
        val selectedIdsArray = inputData.getLongArray(KEY_TARGET_MEDIA_IDS)

        val targetProfileId = busManualPair?.first ?: inputProfileId
        val targetIds = busManualPair?.second?.takeIf { it.isNotEmpty() }
            ?: selectedIdsArray?.toSet()?.takeIf { it.isNotEmpty() }

        val res = app.container.syncEngine.runSync(
            targetProfileId = targetProfileId,
            targetMediaIds = targetIds,
            onNotificationUpdate = { title, text, progress, max ->
                try {
                    setForeground(createForegroundInfo(title, text, progress, max))
                } catch (_: Exception) {
                }
            },
        )

        return if (res.isSuccess) Result.success() else Result.retry()
    }

    private fun createForegroundInfo(
        title: String,
        text: String,
        progress: Int,
        max: Int,
    ): ForegroundInfo {
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, max <= 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "oss_album_sync_channel"
        const val NOTIFICATION_ID = 2001
        const val KEY_TARGET_MEDIA_IDS = "target_media_ids"
        const val KEY_TARGET_PROFILE_ID = "target_profile_id"
        private const val PERIODIC_WORK_NAME = "oss_periodic_auto_backup"
        private const val IMMEDIATE_SYNC_WORK_NAME = "oss_immediate_sync"

        fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "相册备份与传输服务",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "在上传照片和视频到阿里云 OSS 时保持传输不断线"
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun updatePeriodicSchedule(context: Context, config: OssConfig) {
            val wm = WorkManager.getInstance(context)
            if (!config.autoBackupEnabled || !config.isConfigured || config.selectedAutoFolders.isEmpty()) {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (config.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .setRequiresCharging(config.chargingOnly)
                .build()

            val interval = config.syncIntervalHours.coerceIn(1, 24).toLong()
            val req = PeriodicWorkRequestBuilder<AlbumSyncWorker>(interval, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            wm.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun enqueueImmediateAutoSync(context: Context, profileId: String?) {
            val req = OneTimeWorkRequestBuilder<AlbumSyncWorker>()
                .setInputData(workDataOf(KEY_TARGET_PROFILE_ID to profileId))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_SYNC_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                req,
            )
        }

        fun enqueueSelectedUpload(context: Context, profileId: String?, mediaIds: Set<Long>) {
            if (mediaIds.isEmpty()) return
            SyncStateBus.setPendingManualSelection(profileId, mediaIds)
            val smallPayload = if (mediaIds.size <= 500) {
                workDataOf(
                    KEY_TARGET_PROFILE_ID to profileId,
                    KEY_TARGET_MEDIA_IDS to mediaIds.toLongArray(),
                )
            } else {
                workDataOf(KEY_TARGET_PROFILE_ID to profileId)
            }
            val req = OneTimeWorkRequestBuilder<AlbumSyncWorker>()
                .setInputData(smallPayload)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
