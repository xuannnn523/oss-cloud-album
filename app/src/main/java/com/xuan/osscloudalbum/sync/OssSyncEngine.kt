package com.xuan.osscloudalbum.sync

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.xuan.osscloudalbum.data.db.CloudObjectEntity
import com.xuan.osscloudalbum.data.db.MediaDao
import com.xuan.osscloudalbum.data.db.SyncStatus
import com.xuan.osscloudalbum.data.db.SyncedMediaEntity
import com.xuan.osscloudalbum.data.local.LocalMediaItem
import com.xuan.osscloudalbum.data.local.LocalMediaScanner
import com.xuan.osscloudalbum.data.oss.OssDirectClient
import com.xuan.osscloudalbum.data.prefs.OssSettingsStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class OssSyncEngine(
    private val appContext: Context,
    private val settingsStore: OssSettingsStore,
    private val mediaDao: MediaDao,
    private val ossClient: OssDirectClient,
    private val localScanner: LocalMediaScanner,
) {
    private val syncMutex = Mutex()

    /**
     * Runs either a manual upload for specific MediaStore IDs, or an automatic incremental sync
     * pinned to the specified (or currently active) Bucket profile.
     */
    suspend fun runSync(
        targetProfileId: String? = null,
        targetMediaIds: Set<Long>? = null,
        onNotificationUpdate: suspend (title: String, text: String, progress: Int, max: Int) -> Unit = { _, _, _, _ -> },
    ): Result<String> {
        if (syncMutex.isLocked && targetMediaIds == null) {
            return Result.failure(IllegalStateException("已有同步任务正在运行中"))
        }

        return syncMutex.withLock {
            val config = settingsStore.config.value.configForProfile(targetProfileId)
            if (!config.isConfigured) {
                SyncStateBus.finish("未配置阿里云 OSS 参数，请先在「传输与设置」页添加 Bucket")
                return@withLock Result.failure(IllegalStateException("请先配置阿里云 OSS"))
            }

            val bucketName = config.bucketName
            val allLocal = localScanner.scanAllMedia()
            val selectedItems: List<LocalMediaItem> = if (targetMediaIds != null) {
                allLocal.filter { it.id in targetMediaIds }
            } else {
                val enabledFolders = config.selectedAutoFolders
                if (enabledFolders.isEmpty()) {
                    SyncStateBus.finish("当前桶「$bucketName」未开启自动备份目录，请在「本机」页打开对应文件夹开关")
                    return@withLock Result.failure(IllegalStateException("未开启任何自动备份文件夹"))
                }
                allLocal.filter { it.relativePath in enabledFolders }
            }

            // Expand paired dual-file Live Photos (`IMG_xxx.jpg` + `IMG_xxx.mp4`) so BOTH files
            // are always uploaded together atomically to OSS, keeping vivo Live Photos 100% intact!
            val candidates: List<LocalMediaItem> = buildList(selectedItems.size * 2) {
                for (item in selectedItems) {
                    add(item)
                    item.companionLiveVideo?.let { add(it) }
                }
            }

            if (candidates.isEmpty()) {
                val msg = "没有找到待处理的照片或视频"
                SyncStateBus.finish(msg)
                return@withLock Result.success(msg)
            }

            val modeLabel = if (targetMediaIds != null) "手动选传" else "增量自动备份"
            SyncStateBus.start(bucketName, modeLabel, candidates.size)

            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "OssCloudAlbum:SyncWakeLock",
            ).apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }

            val wifiManager = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val wifiLockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val wifiLock = wifiManager.createWifiLock(
                wifiLockMode,
                "OssCloudAlbum:SyncWifiLock",
            ).apply {
                setReferenceCounted(false)
                try {
                    acquire()
                } catch (_: Exception) {
                }
            }

            try {
                for ((index, item) in candidates.withIndex()) {
                    if (SyncStateBus.cancelRequested.get()) {
                        val cur = SyncStateBus.state.value
                        val msg = "已暂停向「$bucketName」上传：本次新增 ${cur.uploadedCount} 项，跳过 ${cur.skippedCount} 项（断点已保留）"
                        SyncStateBus.finish(msg)
                        return@withLock Result.success(msg)
                    }

                    val objectKey = ossClient.buildObjectKey(
                        rootPrefix = config.rootPrefix,
                        relativePath = item.relativePath,
                        displayName = item.displayName,
                    )

                    // 1. Per-Bucket local DB check
                    val localRecord = mediaDao.getSyncedByKey(bucketName, objectKey)
                    if (localRecord != null &&
                        localRecord.status == SyncStatus.SYNCED &&
                        localRecord.sizeBytes == item.sizeBytes &&
                        localRecord.dateModifiedSec == item.dateModifiedSec
                    ) {
                        SyncStateBus.recordItemFinished(uploaded = false, skipped = true, failed = false)
                        if (index % 25 == 0 || index == candidates.lastIndex) {
                            onNotificationUpdate(
                                "上传至 $bucketName · $modeLabel",
                                "跳过已备份 (${index + 1}/${candidates.size}): ${item.displayName}",
                                index + 1,
                                candidates.size,
                            )
                        }
                        continue
                    }

                    SyncStateBus.updateCurrentFile("${item.relativePath}${item.displayName}", 0)
                    onNotificationUpdate(
                        "上传至 $bucketName (${index + 1}/${candidates.size})",
                        "正在上传：${item.relativePath}${item.displayName}",
                        index,
                        candidates.size,
                    )

                    try {
                        // 2. Remote OSS HeadObject check on this specific Bucket
                        val (alreadyOnRemote, remoteEtag) = ossClient.remoteObjectMatchesSize(
                            config = config,
                            objectKey = objectKey,
                            expectedSizeBytes = item.sizeBytes,
                        )
                        if (alreadyOnRemote) {
                            val now = System.currentTimeMillis()
                            mediaDao.upsertSynced(
                                SyncedMediaEntity(
                                    bucketName = bucketName,
                                    objectKey = objectKey,
                                    mediaStoreId = item.id,
                                    relativePath = item.relativePath,
                                    displayName = item.displayName,
                                    sizeBytes = item.sizeBytes,
                                    dateModifiedSec = item.dateModifiedSec,
                                    dateTakenMillis = item.dateTakenMillis,
                                    mimeType = item.mimeType,
                                    eTag = remoteEtag,
                                    status = SyncStatus.SYNCED,
                                    errorMessage = null,
                                    syncedAtMillis = now,
                                )
                            )
                            mediaDao.insertCloudObjects(
                                listOf(
                                    CloudObjectEntity(
                                        bucketName = bucketName,
                                        objectKey = objectKey,
                                        folderPath = item.relativePath,
                                        fileName = item.displayName,
                                        sizeBytes = item.sizeBytes,
                                        lastModifiedMillis = now,
                                        takenAtMillis = item.dateTakenMillis,
                                        isVideo = item.isVideo,
                                        eTag = remoteEtag ?: "",
                                    )
                                )
                            )
                            SyncStateBus.recordItemFinished(uploaded = false, skipped = true, failed = false)
                            continue
                        }

                        // 3. Upload original bytes
                        var lastReportedPct = -1
                        val eTag = ossClient.uploadMediaUri(
                            config = config,
                            contentUri = item.contentUri,
                            objectKey = objectKey,
                            mimeType = item.mimeType,
                            sizeBytes = item.sizeBytes,
                            takenAtMillis = item.dateTakenMillis,
                            onProgress = { curBytes, totalBytes ->
                                val pct = if (totalBytes > 0) ((curBytes * 100L) / totalBytes).toInt() else 0
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    SyncStateBus.updateCurrentFile(
                                        "${item.relativePath}${item.displayName}",
                                        pct,
                                    )
                                }
                            },
                        )

                        val now = System.currentTimeMillis()
                        mediaDao.upsertSynced(
                            SyncedMediaEntity(
                                bucketName = bucketName,
                                objectKey = objectKey,
                                mediaStoreId = item.id,
                                relativePath = item.relativePath,
                                displayName = item.displayName,
                                sizeBytes = item.sizeBytes,
                                dateModifiedSec = item.dateModifiedSec,
                                dateTakenMillis = item.dateTakenMillis,
                                mimeType = item.mimeType,
                                eTag = eTag,
                                status = SyncStatus.SYNCED,
                                errorMessage = null,
                                syncedAtMillis = now,
                            )
                        )
                        mediaDao.insertCloudObjects(
                            listOf(
                                CloudObjectEntity(
                                    bucketName = bucketName,
                                    objectKey = objectKey,
                                    folderPath = item.relativePath,
                                    fileName = item.displayName,
                                    sizeBytes = item.sizeBytes,
                                    lastModifiedMillis = now,
                                    takenAtMillis = item.dateTakenMillis,
                                    isVideo = item.isVideo,
                                    eTag = eTag ?: "",
                                )
                            )
                        )
                        SyncStateBus.recordItemFinished(uploaded = true, skipped = false, failed = false)
                    } catch (e: Exception) {
                        mediaDao.upsertSynced(
                            SyncedMediaEntity(
                                bucketName = bucketName,
                                objectKey = objectKey,
                                mediaStoreId = item.id,
                                relativePath = item.relativePath,
                                displayName = item.displayName,
                                sizeBytes = item.sizeBytes,
                                dateModifiedSec = item.dateModifiedSec,
                                dateTakenMillis = item.dateTakenMillis,
                                mimeType = item.mimeType,
                                eTag = null,
                                status = SyncStatus.FAILED,
                                errorMessage = e.message,
                                syncedAtMillis = System.currentTimeMillis(),
                            )
                        )
                        SyncStateBus.recordItemFinished(uploaded = false, skipped = false, failed = true)
                    }
                }

                val finalState = SyncStateBus.state.value
                val summary = "「$bucketName」$modeLabel 完成：新增上传 ${finalState.uploadedCount} 项，已存在跳过 ${finalState.skippedCount} 项" +
                    if (finalState.failedCount > 0) "，失败 ${finalState.failedCount} 项" else ""
                SyncStateBus.finish(summary)
                Result.success(summary)
            } finally {
                if (wifiLock.isHeld) {
                    try {
                        wifiLock.release()
                    } catch (_: Exception) {
                    }
                }
                if (wakeLock.isHeld) {
                    try {
                        wakeLock.release()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
