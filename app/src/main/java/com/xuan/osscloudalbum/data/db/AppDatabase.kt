package com.xuan.osscloudalbum.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [SyncedMediaEntity::class, CloudObjectEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                val legacyBucket = context.applicationContext
                    .getSharedPreferences("oss_app_prefs", Context.MODE_PRIVATE)
                    .getString("bucket_name", "")
                    ?.trim()
                    ?.replace("'", "''")
                    .orEmpty()

                val migration1To2 = object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `synced_media_new` (
                                `bucketName` TEXT NOT NULL,
                                `objectKey` TEXT NOT NULL,
                                `mediaStoreId` INTEGER NOT NULL,
                                `relativePath` TEXT NOT NULL,
                                `displayName` TEXT NOT NULL,
                                `sizeBytes` INTEGER NOT NULL,
                                `dateModifiedSec` INTEGER NOT NULL,
                                `dateTakenMillis` INTEGER NOT NULL,
                                `mimeType` TEXT NOT NULL,
                                `eTag` TEXT,
                                `status` TEXT NOT NULL,
                                `errorMessage` TEXT,
                                `syncedAtMillis` INTEGER NOT NULL,
                                PRIMARY KEY(`bucketName`, `objectKey`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT OR REPLACE INTO `synced_media_new` (
                                `bucketName`, `objectKey`, `mediaStoreId`, `relativePath`, `displayName`,
                                `sizeBytes`, `dateModifiedSec`, `dateTakenMillis`, `mimeType`, `eTag`,
                                `status`, `errorMessage`, `syncedAtMillis`
                            )
                            SELECT
                                '$legacyBucket', `objectKey`, `mediaStoreId`, `relativePath`, `displayName`,
                                `sizeBytes`, `dateModifiedSec`, `dateTakenMillis`, `mimeType`, `eTag`,
                                `status`, `errorMessage`, `syncedAtMillis`
                            FROM `synced_media`
                            """.trimIndent()
                        )
                        db.execSQL("DROP TABLE `synced_media`")
                        db.execSQL("ALTER TABLE `synced_media_new` RENAME TO `synced_media`")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `cloud_objects_new` (
                                `bucketName` TEXT NOT NULL,
                                `objectKey` TEXT NOT NULL,
                                `folderPath` TEXT NOT NULL,
                                `fileName` TEXT NOT NULL,
                                `sizeBytes` INTEGER NOT NULL,
                                `lastModifiedMillis` INTEGER NOT NULL,
                                `takenAtMillis` INTEGER NOT NULL,
                                `isVideo` INTEGER NOT NULL,
                                `eTag` TEXT NOT NULL,
                                PRIMARY KEY(`bucketName`, `objectKey`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT OR REPLACE INTO `cloud_objects_new` (
                                `bucketName`, `objectKey`, `folderPath`, `fileName`, `sizeBytes`,
                                `lastModifiedMillis`, `takenAtMillis`, `isVideo`, `eTag`
                            )
                            SELECT
                                '$legacyBucket', `objectKey`, `folderPath`, `fileName`, `sizeBytes`,
                                `lastModifiedMillis`, `takenAtMillis`, `isVideo`, `eTag`
                            FROM `cloud_objects`
                            """.trimIndent()
                        )
                        db.execSQL("DROP TABLE `cloud_objects`")
                        db.execSQL("ALTER TABLE `cloud_objects_new` RENAME TO `cloud_objects`")
                    }
                }

                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "oss_cloud_album.db",
                )
                    .addMigrations(migration1To2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
