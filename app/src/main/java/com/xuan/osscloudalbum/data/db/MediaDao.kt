package com.xuan.osscloudalbum.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {
    @Query("SELECT * FROM synced_media WHERE bucketName = :bucketName AND status = 'SYNCED'")
    fun observeSyncedMedia(bucketName: String): Flow<List<SyncedMediaEntity>>

    @Query("SELECT * FROM synced_media WHERE bucketName = :bucketName ORDER BY syncedAtMillis DESC LIMIT 200")
    fun observeRecentLogs(bucketName: String): Flow<List<SyncedMediaEntity>>

    @Query("SELECT * FROM synced_media WHERE bucketName = :bucketName AND objectKey = :objectKey LIMIT 1")
    suspend fun getSyncedByKey(bucketName: String, objectKey: String): SyncedMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSynced(entity: SyncedMediaEntity)

    @Query("DELETE FROM synced_media WHERE bucketName = :bucketName AND status = 'FAILED'")
    suspend fun clearFailedRecords(bucketName: String)

    @Query("DELETE FROM synced_media WHERE bucketName = :bucketName AND objectKey = :objectKey")
    suspend fun deleteSyncedByKey(bucketName: String, objectKey: String)

    @Query("DELETE FROM synced_media WHERE bucketName = :bucketName AND objectKey IN (:objectKeys)")
    suspend fun deleteSyncedByKeysBatch(bucketName: String, objectKeys: List<String>)

    @Query("SELECT * FROM synced_media WHERE bucketName = :bucketName AND status = 'SYNCED'")
    suspend fun getSyncedMediaForBucket(bucketName: String): List<SyncedMediaEntity>

    @Query(
        "SELECT * FROM cloud_objects WHERE bucketName = :bucketName " +
            "ORDER BY takenAtMillis DESC, lastModifiedMillis DESC, fileName DESC"
    )
    fun observeCloudObjects(bucketName: String): Flow<List<CloudObjectEntity>>

    @Query("SELECT * FROM cloud_objects WHERE bucketName = :bucketName")
    suspend fun getCloudObjectsForBucket(bucketName: String): List<CloudObjectEntity>

    @Query("SELECT DISTINCT folderPath FROM cloud_objects WHERE bucketName = :bucketName ORDER BY folderPath ASC")
    fun observeCloudFolders(bucketName: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCloudObjects(items: List<CloudObjectEntity>)

    @Query("DELETE FROM cloud_objects WHERE bucketName = :bucketName")
    suspend fun clearCloudObjects(bucketName: String)

    @Query("DELETE FROM cloud_objects WHERE bucketName = :bucketName AND objectKey = :objectKey")
    suspend fun deleteCloudObject(bucketName: String, objectKey: String)

    @Query("DELETE FROM cloud_objects WHERE bucketName = :bucketName AND objectKey IN (:objectKeys)")
    suspend fun deleteCloudObjectsBatch(bucketName: String, objectKeys: List<String>)

    @Transaction
    suspend fun replaceAllCloudObjects(bucketName: String, items: List<CloudObjectEntity>) {
        clearCloudObjects(bucketName)
        insertCloudObjects(items)
    }
}
