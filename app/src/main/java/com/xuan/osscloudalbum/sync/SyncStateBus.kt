package com.xuan.osscloudalbum.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

data class SyncProgressState(
    val isRunning: Boolean = false,
    val targetBucketName: String = "",
    val modeLabel: String = "",
    val currentFileName: String = "",
    val currentFilePercent: Int = 0,
    val processedCount: Int = 0,
    val uploadedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val totalCount: Int = 0,
    val lastMessage: String = "尚未执行同步任务",
)

object SyncStateBus {
    private val _state = MutableStateFlow(SyncProgressState())
    val state: StateFlow<SyncProgressState> = _state.asStateFlow()

    val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var pendingManualSelection: Pair<String?, Set<Long>>? = null

    fun setPendingManualSelection(profileId: String?, ids: Set<Long>) {
        pendingManualSelection = profileId to ids
    }

    fun consumePendingManualSelection(): Pair<String?, Set<Long>>? {
        val pair = pendingManualSelection
        pendingManualSelection = null
        return pair
    }

    fun start(bucketName: String, modeLabel: String, totalCount: Int) {
        cancelRequested.set(false)
        _state.value = SyncProgressState(
            isRunning = true,
            targetBucketName = bucketName,
            modeLabel = modeLabel,
            totalCount = totalCount,
            lastMessage = "正在准备上传至「$bucketName」· $modeLabel（共 $totalCount 项）…",
        )
    }

    fun updateCurrentFile(fileName: String, percent: Int) {
        _state.update {
            it.copy(
                currentFileName = fileName,
                currentFilePercent = percent.coerceIn(0, 100),
            )
        }
    }

    fun recordItemFinished(uploaded: Boolean, skipped: Boolean, failed: Boolean) {
        _state.update { cur ->
            val newUploaded = cur.uploadedCount + if (uploaded) 1 else 0
            val newSkipped = cur.skippedCount + if (skipped) 1 else 0
            val newFailed = cur.failedCount + if (failed) 1 else 0
            val newProcessed = cur.processedCount + 1
            cur.copy(
                processedCount = newProcessed,
                uploadedCount = newUploaded,
                skippedCount = newSkipped,
                failedCount = newFailed,
                currentFilePercent = 100,
                lastMessage = "目标桶「${cur.targetBucketName}」进度 $newProcessed/${cur.totalCount}（新增上传 $newUploaded，跳过 $newSkipped，失败 $newFailed）",
            )
        }
    }

    fun finish(summary: String) {
        _state.update {
            it.copy(
                isRunning = false,
                currentFileName = "",
                currentFilePercent = 0,
                lastMessage = summary,
            )
        }
    }

    fun requestCancel() {
        cancelRequested.set(true)
    }
}
