package com.xuan.osscloudalbum.data.db

import androidx.room.Entity

object SyncStatus {
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
    const val UPLOADING = "UPLOADING"
}

@Entity(
    tableName = "synced_media",
    primaryKeys = ["bucketName", "objectKey"],
)
data class SyncedMediaEntity(
    val bucketName: String,
    val objectKey: String,
    val mediaStoreId: Long,
    val relativePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val dateTakenMillis: Long,
    val mimeType: String,
    val eTag: String?,
    val status: String,
    val errorMessage: String?,
    val syncedAtMillis: Long,
)

@Entity(
    tableName = "cloud_objects",
    primaryKeys = ["bucketName", "objectKey"],
)
data class CloudObjectEntity(
    val bucketName: String,
    val objectKey: String,
    val folderPath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val takenAtMillis: Long,
    val isVideo: Boolean,
    val eTag: String,
)
