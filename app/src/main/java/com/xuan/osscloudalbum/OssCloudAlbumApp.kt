package com.xuan.osscloudalbum

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.xuan.osscloudalbum.data.db.AppDatabase
import com.xuan.osscloudalbum.data.local.LocalMediaScanner
import com.xuan.osscloudalbum.data.monitor.TrafficMeter
import com.xuan.osscloudalbum.data.oss.OssDirectClient
import com.xuan.osscloudalbum.data.prefs.OssSettingsStore
import com.xuan.osscloudalbum.sync.AlbumSyncWorker
import com.xuan.osscloudalbum.sync.OssSyncEngine

class AppContainer(context: Application) {
    val settingsStore = OssSettingsStore(context)
    val database = AppDatabase.getInstance(context)
    val mediaDao = database.mediaDao()
    internal val traffic = TrafficMeter(context, settingsStore)
    val ossClient = OssDirectClient(context, traffic)
    val localScanner = LocalMediaScanner(context)
    val syncEngine = OssSyncEngine(
        appContext = context,
        settingsStore = settingsStore,
        mediaDao = mediaDao,
        ossClient = ossClient,
        localScanner = localScanner,
    )
}

class OssCloudAlbumApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlbumSyncWorker.ensureNotificationChannel(this)
        AlbumSyncWorker.updatePeriodicSchedule(this, container.settingsStore.config.value)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(container.traffic.mediaClient)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("album_thumb_cache"))
                    .maxSizeBytes(512L * 1024L * 1024L) // 512 MB thumbnail cache for silky scrolling
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
