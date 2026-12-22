package com.xuan.osscloudalbum

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import java.io.File

class AppContainer(context: Application) {
    private val appContext: Application = context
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

    @OptIn(UnstableApi::class)
    val videoCache: SimpleCache by lazy {
        val cacheDir = File(appContext.cacheDir, "video_cache").apply { mkdirs() }
        val evictor = LeastRecentlyUsedCacheEvictor(VIDEO_CACHE_MAX_BYTES)
        val databaseProvider = StandaloneDatabaseProvider(appContext)
        SimpleCache(cacheDir, evictor, databaseProvider)
    }

    @OptIn(UnstableApi::class)
    fun createCachedVideoMediaSourceFactory(context: Context): DefaultMediaSourceFactory {
        val httpFactory = OkHttpDataSource.Factory(traffic.mediaClient)
        val upstreamFactory = DefaultDataSource.Factory(context, httpFactory)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(videoCache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(cacheDataSourceFactory)
    }

    @OptIn(UnstableApi::class)
    fun createLocalVideoMediaSourceFactory(context: Context): DefaultMediaSourceFactory {
        val httpFactory = OkHttpDataSource.Factory(traffic.mediaClient)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        return DefaultMediaSourceFactory(dataSourceFactory)
    }

    companion object {
        const val COIL_DISK_CACHE_MAX_BYTES = 1024L * 1024L * 1024L // 1 GB
        const val VIDEO_CACHE_MAX_BYTES = 512L * 1024L * 1024L // 512 MB
    }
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
            .respectCacheHeaders(false)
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
                    .maxSizeBytes(AppContainer.COIL_DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
