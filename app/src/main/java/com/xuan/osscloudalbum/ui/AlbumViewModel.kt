package com.xuan.osscloudalbum.ui

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xuan.osscloudalbum.BuildConfig
import com.xuan.osscloudalbum.OssCloudAlbumApp
import com.xuan.osscloudalbum.data.db.CloudObjectEntity
import com.xuan.osscloudalbum.data.db.SyncedMediaEntity
import com.xuan.osscloudalbum.data.local.LocalAlbumFolder
import com.xuan.osscloudalbum.data.local.LocalMediaItem
import com.xuan.osscloudalbum.data.local.LocalMediaScanner
import com.xuan.osscloudalbum.data.monitor.MonitorRepository
import com.xuan.osscloudalbum.data.oss.OssDirectClient
import com.xuan.osscloudalbum.data.oss.RemoteAppUpdateInfo
import com.xuan.osscloudalbum.data.prefs.MonitorSettings
import com.xuan.osscloudalbum.data.prefs.OssConfig
import com.xuan.osscloudalbum.sync.AlbumSyncWorker
import com.xuan.osscloudalbum.sync.SyncProgressState
import com.xuan.osscloudalbum.sync.SyncStateBus
import com.xuan.osscloudalbum.util.CacheKeyUtils
import com.xuan.osscloudalbum.util.FormatUtils
import com.xuan.osscloudalbum.util.LocalMediaRef
import com.xuan.osscloudalbum.util.LocalMediaReuseIndex
import com.xuan.osscloudalbum.util.MediaDetailedInfo
import com.xuan.osscloudalbum.util.MediaInspector
import com.xuan.osscloudalbum.util.MotionPhotoHelper
import com.xuan.osscloudalbum.util.MotionPhotoProbeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Represents a single visual entry in the Cloud Album timeline:
 * - Either a regular photo, a standalone video, OR a paired dual-file Live Photo
 *   (e.g. vivo OriginOS `IMG_xxxx.jpg` + `IMG_xxxx.mp4` merged into ONE Live Photo card!).
 */
data class CloudDisplayItem(
    val primary: CloudObjectEntity,
    val companionLiveVideo: CloudObjectEntity? = null,
    val isFavorite: Boolean = false,
) {
    val bucketName: String get() = primary.bucketName
    val objectKey: String get() = primary.objectKey
    val folderPath: String get() = primary.folderPath
    val fileName: String get() = primary.fileName
    val takenAtMillis: Long get() = primary.takenAtMillis
    val isVideo: Boolean get() = primary.isVideo
    val isPairedLivePhoto: Boolean get() = !primary.isVideo && companionLiveVideo != null
    val totalSizeBytes: Long get() = primary.sizeBytes + (companionLiveVideo?.sizeBytes ?: 0L)
}

data class CloudFilterStats(
    val favoriteCount: Int = 0,
    val liveCount: Int = 0,
    val videoCount: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as OssCloudAlbumApp).container
    private val settingsStore = container.settingsStore
    private val mediaDao = container.mediaDao
    private val ossClient = container.ossClient
    private val localScanner = container.localScanner

    internal val monitoring = MonitorRepository()
    internal val localUsage = container.traffic.usage.asStateFlow()
    internal val monitorSettings = settingsStore.monitor
    internal fun saveMonitor(value: MonitorSettings) =
        settingsStore.saveMonitor(value)

    val ossConfig: StateFlow<OssConfig> = settingsStore.config
    val syncProgress: StateFlow<SyncProgressState> = SyncStateBus.state

    private val activeBucketFlow = ossConfig
        .map { it.bucketName }
        .distinctUntilChanged()

    private val _selectedCloudFolder = MutableStateFlow<String?>(null)
    val selectedCloudFolder: StateFlow<String?> = _selectedCloudFolder.asStateFlow()

    private val _cloudSearchQuery = MutableStateFlow("")
    val cloudSearchQuery: StateFlow<String> = _cloudSearchQuery.asStateFlow()

    private val _customFoldersVersion = MutableStateFlow(0)

    private val _isRefreshingCloud = MutableStateFlow(false)
    val isRefreshingCloud: StateFlow<Boolean> = _isRefreshingCloud.asStateFlow()

    private val _cloudError = MutableStateFlow<String?>(null)
    val cloudError: StateFlow<String?> = _cloudError.asStateFlow()

    private val _localFolders = MutableStateFlow<List<LocalAlbumFolder>>(emptyList())
    val localFolders: StateFlow<List<LocalAlbumFolder>> = _localFolders.asStateFlow()

    private val _isScanningLocal = MutableStateFlow(false)
    val isScanningLocal: StateFlow<Boolean> = _isScanningLocal.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _updateUiState = MutableStateFlow(AppUpdateUiState())
    val updateUiState: StateFlow<AppUpdateUiState> = _updateUiState.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _viewerInitialIndex = MutableStateFlow<Int?>(null)
    val viewerInitialIndex: StateFlow<Int?> = _viewerInitialIndex.asStateFlow()

    fun openCloudViewer(index: Int) {
        _viewerInitialIndex.value = index
    }

    fun closeCloudViewer() {
        _viewerInitialIndex.value = null
    }

    data class BatchCloudOpState(
        val isRunning: Boolean = false,
        val actionLabel: String = "",
        val currentFileName: String = "",
        val processedCount: Int = 0,
        val successCount: Int = 0,
        val failedCount: Int = 0,
        val totalCount: Int = 0,
    )

    private val _batchCloudOpState = MutableStateFlow(BatchCloudOpState())
    val batchCloudOpState: StateFlow<BatchCloudOpState> = _batchCloudOpState.asStateFlow()
    private var batchOpJob: Job? = null

    private var autoCheckedSession = false

    private val activeCloudObjectsFlow = activeBucketFlow.flatMapLatest { bucket ->
        if (bucket.isBlank()) flowOf(emptyList()) else mediaDao.observeCloudObjects(bucket)
    }

    // Raw paired items across all folders (with `isFavorite` resolved from `收藏/` folder presence)
    private val allPairedCloudItemsFlow = activeCloudObjectsFlow.map { rawList ->
        val paired = pairCloudLivePhotos(rawList)
        val favoriteNamesLower = paired
            .asSequence()
            .filter { it.folderPath == FAVORITES_FOLDER }
            .map { it.fileName.lowercase(Locale.ROOT) }
            .toSet()
        if (favoriteNamesLower.isEmpty()) {
            paired
        } else {
            paired.map { item ->
                val starred = item.folderPath == FAVORITES_FOLDER ||
                    item.fileName.lowercase(Locale.ROOT) in favoriteNamesLower
                if (starred != item.isFavorite) item.copy(isFavorite = starred) else item
            }
        }
    }

    // Deduplicated timeline items (prevents `收藏/` mirror copies from showing twice in "全部")
    private val deduplicatedCloudTimelineFlow = allPairedCloudItemsFlow.map { allItems ->
        val nonFavNamesLower = allItems
            .asSequence()
            .filter { it.folderPath != FAVORITES_FOLDER }
            .map { it.fileName.lowercase(Locale.ROOT) }
            .toSet()
        allItems.filter { item ->
            item.folderPath != FAVORITES_FOLDER ||
                item.fileName.lowercase(Locale.ROOT) !in nonFavNamesLower
        }
    }

    val cloudFilterStats: StateFlow<CloudFilterStats> = combine(
        allPairedCloudItemsFlow,
        deduplicatedCloudTimelineFlow,
    ) { allItems, dedupItems ->
        val favCount = allItems.count { it.folderPath == FAVORITES_FOLDER }
        val liveCount = dedupItems.count { it.isPairedLivePhoto }
        val vidCount = dedupItems.count { it.isVideo }
        CloudFilterStats(
            favoriteCount = favCount,
            liveCount = liveCount,
            videoCount = vidCount,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CloudFilterStats())

    val cloudFolders: StateFlow<List<String>> = combine(
        activeBucketFlow.flatMapLatest { bucket ->
            if (bucket.isBlank()) flowOf(emptyList()) else mediaDao.observeCloudFolders(bucket)
        },
        activeBucketFlow,
        _customFoldersVersion,
    ) { dbFolders, bucket, _ ->
        val merged = LinkedHashSet<String>()
        dbFolders.forEach { if (it.isNotBlank() && it != FAVORITES_FOLDER) merged.add(it) }
        settingsStore.getCustomCloudFolders(bucket).forEach {
            if (it.isNotBlank() && it != FAVORITES_FOLDER) merged.add(it)
        }
        merged.sorted()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredCloudObjects: StateFlow<List<CloudDisplayItem>> = combine(
        allPairedCloudItemsFlow,
        deduplicatedCloudTimelineFlow,
        _selectedCloudFolder,
        _cloudSearchQuery,
    ) { allRaw, dedupAll, filterKey, rawQuery ->
        val base = when {
            filterKey.isNullOrBlank() -> dedupAll
            filterKey == FAVORITES_FOLDER -> allRaw.filter { it.folderPath == FAVORITES_FOLDER }
            filterKey == FILTER_LIVE_PHOTOS -> dedupAll.filter { it.isPairedLivePhoto }
            filterKey == FILTER_VIDEOS -> dedupAll.filter { it.isVideo }
            else -> allRaw.filter { it.folderPath == filterKey }
        }
        val query = rawQuery.trim().lowercase(Locale.ROOT)
        if (query.isEmpty()) {
            base
        } else {
            base.filter { item -> matchesCloudSearchQuery(item, query) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncedKeySet: StateFlow<Set<String>> = activeBucketFlow.flatMapLatest { bucket ->
        if (bucket.isBlank()) {
            flowOf(emptySet())
        } else {
            combine(
                mediaDao.observeSyncedMedia(bucket),
                mediaDao.observeCloudObjects(bucket),
            ) { localSynced, cloudItems ->
                val set = HashSet<String>(localSynced.size + cloudItems.size)
                localSynced.forEach { set.add(it.objectKey) }
                cloudItems.forEach { set.add(it.objectKey) }
                set
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val recentLogs: StateFlow<List<SyncedMediaEntity>> = activeBucketFlow.flatMapLatest { bucket ->
        if (bucket.isBlank()) flowOf(emptyList()) else mediaDao.observeRecentLogs(bucket)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _invalidLocalKeys = MutableStateFlow<Set<String>>(emptySet())
    val invalidLocalKeys: StateFlow<Set<String>> = _invalidLocalKeys.asStateFlow()

    private val motionProbePrefs by lazy {
        getApplication<Application>().getSharedPreferences("motion_photo_probe_cache", Context.MODE_PRIVATE)
    }
    private val motionProbeMemoryCache = ConcurrentHashMap<String, MotionPhotoProbeResult>()

    /**
     * Lightweight `objectKey -> LocalMediaRef` map built from local MediaStore scan results
     * and `synced_media` records so already-local photos/videos open with 0 public egress traffic.
     */
    val localMediaIndex: StateFlow<Map<String, LocalMediaRef>> = combine(
        activeBucketFlow.flatMapLatest { bucket ->
            if (bucket.isBlank()) flowOf(emptyList()) else mediaDao.observeSyncedMedia(bucket)
        },
        _localFolders,
        ossConfig.map { it.rootPrefix }.distinctUntilChanged(),
    ) { syncedRows, folders, rootPrefix ->
        val map = HashMap<String, LocalMediaRef>(syncedRows.size + 256)
        for (folder in folders) {
            for (item in folder.items) {
                val key = ossClient.buildObjectKey(rootPrefix, item.relativePath, item.displayName)
                map[key] = LocalMediaRef(
                    uriString = item.contentUri.toString(),
                    sizeBytes = item.sizeBytes,
                    isVideo = item.isVideo,
                )
                item.companionLiveVideo?.let { comp ->
                    val compKey = ossClient.buildObjectKey(rootPrefix, comp.relativePath, comp.displayName)
                    map[compKey] = LocalMediaRef(
                        uriString = comp.contentUri.toString(),
                        sizeBytes = comp.sizeBytes,
                        isVideo = true,
                    )
                }
            }
        }
        for (row in syncedRows) {
            if (row.objectKey in map || row.mediaStoreId <= 0L || row.sizeBytes <= 0L) continue
            val ext = row.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val isVid = row.mimeType.startsWith("video/", ignoreCase = true) ||
                ext in OssDirectClient.VIDEO_EXTENSIONS
            val uri = if (isVid) {
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, row.mediaStoreId)
            } else {
                ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, row.mediaStoreId)
            }
            map[row.objectKey] = LocalMediaRef(
                uriString = uri.toString(),
                sizeBytes = row.sizeBytes,
                isVideo = isVid,
            )
        }
        map
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun markLocalUriFailed(objectKey: String) {
        if (objectKey.isBlank()) return
        val current = _invalidLocalKeys.value
        if (objectKey !in current) {
            _invalidLocalKeys.value = current + objectKey
        }
    }

    fun resolveLocalMediaUri(
        item: CloudObjectEntity,
        index: Map<String, LocalMediaRef> = localMediaIndex.value,
        invalidKeys: Set<String> = _invalidLocalKeys.value,
    ): Uri? {
        val uriStr = LocalMediaReuseIndex.resolveLocalUriIfMatched(
            objectKey = item.objectKey,
            expectedSizeBytes = item.sizeBytes,
            localIndex = index,
            invalidatedKeys = invalidKeys,
        ) ?: return null
        return runCatching { Uri.parse(uriStr) }.getOrNull()
    }

    fun getCachedOriginalFile(item: CloudObjectEntity): File? {
        return ossClient.getCachedOriginalFile(
            bucketName = item.bucketName,
            objectKey = item.objectKey,
            eTag = item.eTag,
            expectedSizeBytes = item.sizeBytes,
        )
    }

    fun getImageInfoUrl(item: CloudObjectEntity): String? {
        if (item.isVideo) return null
        return ossClient.presignImageInfoUrl(ossConfig.value, item.objectKey, item.sizeBytes)
    }

    private fun isLocalUriReadable(uri: Uri): Boolean {
        return try {
            getApplication<Application>().contentResolver
                .openAssetFileDescriptor(uri, "r")
                ?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private val totalCloudStatsInternal = deduplicatedCloudTimelineFlow
        .map { list -> list.size to list.sumOf { it.totalSizeBytes } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0 to 0L)

    val totalCloudStats: StateFlow<Pair<Int, Long>> = totalCloudStatsInternal

    init {
        viewModelScope.launch {
            container.traffic.alerts.collect { _events.emit(it) }
        }
        // Automatically close full-screen viewer whenever current photo list becomes empty
        viewModelScope.launch {
            filteredCloudObjects.collect { list ->
                if (list.isEmpty() && _viewerInitialIndex.value != null) {
                    _viewerInitialIndex.value = null
                }
            }
        }

        // Automatically heal & re-sort any previously cached cloud objects so newest photos
        // always appear at the very top immediately after installing/updating the app.
        viewModelScope.launch {
            combine(
                activeBucketFlow,
                _localFolders,
            ) { bucket, folders -> bucket to folders }
                .collectLatest { (bucket, folders) ->
                    if (bucket.isNotBlank()) {
                        repairCachedCloudTimestamps(bucket, folders)
                    }
                }
        }
    }

    private suspend fun buildKnownTakenTimeMap(
        bucketName: String,
        foldersSnapshot: List<LocalAlbumFolder> = _localFolders.value,
    ): Map<String, Long> = withContext(Dispatchers.IO) {
        val map = HashMap<String, Long>(4096)
        val rootPrefix = ossConfig.value.rootPrefix

        for (folder in foldersSnapshot) {
            for (item in folder.items) {
                val key = ossClient.buildObjectKey(rootPrefix, item.relativePath, item.displayName)
                if (item.dateTakenMillis > 0L) {
                    map[key] = item.dateTakenMillis
                }
                item.companionLiveVideo?.let { comp ->
                    val compKey = ossClient.buildObjectKey(rootPrefix, comp.relativePath, comp.displayName)
                    if (comp.dateTakenMillis > 0L) {
                        map[compKey] = item.dateTakenMillis
                    }
                }
            }
        }

        val syncedRows = mediaDao.getSyncedMediaForBucket(bucketName)
        for (row in syncedRows) {
            if (row.dateTakenMillis > 0L && row.objectKey !in map) {
                map[row.objectKey] = row.dateTakenMillis
            }
        }
        map
    }

    private fun enrichCloudItemTimestamps(
        items: List<CloudObjectEntity>,
        knownTakenMap: Map<String, Long>,
    ): List<CloudObjectEntity> {
        return items.map { obj ->
            val fromName = OssDirectClient.parseTakenTimestampFromName(obj.fileName)
            val fromKnown = knownTakenMap[obj.objectKey]
            val bestCandidate = when {
                fromKnown != null && fromName != null -> minOf(fromKnown, fromName)
                fromKnown != null -> fromKnown
                fromName != null -> fromName
                else -> obj.takenAtMillis
            }
            val cleanMillis = OssDirectClient.sanitizeTimestampMillis(bestCandidate, obj.lastModifiedMillis)
            if (cleanMillis != obj.takenAtMillis) obj.copy(takenAtMillis = cleanMillis) else obj
        }
    }

    private suspend fun repairCachedCloudTimestamps(
        bucketName: String,
        foldersSnapshot: List<LocalAlbumFolder>,
    ) = withContext(Dispatchers.IO) {
        val existing = mediaDao.getCloudObjectsForBucket(bucketName)
        if (existing.isEmpty()) return@withContext
        val knownMap = buildKnownTakenTimeMap(bucketName, foldersSnapshot)
        val repaired = enrichCloudItemTimestamps(existing, knownMap)
        val changed = repaired.filterIndexed { idx, item -> item.takenAtMillis != existing[idx].takenAtMillis }
        if (changed.isNotEmpty()) {
            mediaDao.insertCloudObjects(changed)
        }
    }

    fun isLocalItemFullySynced(item: LocalMediaItem, syncedKeys: Set<String>): Boolean {
        val mainKey = buildObjectKeyForLocal(item)
        if (mainKey !in syncedKeys) return false
        val comp = item.companionLiveVideo ?: return true
        return buildObjectKeyForLocal(comp) in syncedKeys
    }

    fun buildObjectKeyForLocal(item: LocalMediaItem): String {
        return ossClient.buildObjectKey(
            rootPrefix = ossConfig.value.rootPrefix,
            relativePath = item.relativePath,
            displayName = item.displayName,
        )
    }

    fun getThumbnailUrl(item: CloudObjectEntity): String? {
        return ossClient.presignThumbnailUrl(
            ossConfig.value,
            item.objectKey,
            item.isVideo,
            item.sizeBytes,
        )
    }

    fun getPreviewUrl(item: CloudObjectEntity): String? {
        return ossClient.presignPreviewUrl(
            ossConfig.value,
            item.objectKey,
            item.isVideo,
            item.sizeBytes,
        )
    }

    fun getOriginalUrl(item: CloudObjectEntity): String? {
        return ossClient.presignOriginalUrl(ossConfig.value, item.objectKey)
    }

    fun selectCloudFolder(folder: String?) {
        _selectedCloudFolder.value = folder
    }

    fun setCloudSearchQuery(query: String) {
        _cloudSearchQuery.value = query
    }

    private fun matchesCloudSearchQuery(item: CloudDisplayItem, query: String): Boolean {
        if (item.fileName.lowercase(Locale.ROOT).contains(query)) return true
        if (item.folderPath.lowercase(Locale.ROOT).contains(query)) return true
        val friendly = LocalMediaScanner.friendlyFolderLabel(item.folderPath).lowercase(Locale.ROOT)
        if (friendly.contains(query)) return true
        val fullDate = FormatUtils.formatFullDateTime(item.takenAtMillis).lowercase(Locale.ROOT)
        if (fullDate.contains(query)) return true
        val headerDate = FormatUtils.formatTimelineDateHeader(item.takenAtMillis).lowercase(Locale.ROOT)
        if (headerDate.contains(query)) return true
        val bubbleDate = FormatUtils.formatFastScrollBubbleDate(item.takenAtMillis).lowercase(Locale.ROOT)
        if (bubbleDate.contains(query)) return true
        if ((query == "实况" || query == "live") && item.isPairedLivePhoto) return true
        if ((query == "视频" || query == "video") && item.isVideo) return true
        if ((query == "收藏" || query == "星标" || query == "star") && item.isFavorite) return true
        return false
    }

    fun switchBucket(profileId: String) {
        if (profileId == ossConfig.value.activeProfileId) return
        settingsStore.switchActiveBucket(profileId)
        _selectedCloudFolder.value = null
        _cloudError.value = null
        val updated = settingsStore.config.value
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), updated)
        _events.tryEmit("已切换至「${updated.bucketAlias.ifBlank { updated.bucketName }}」")
    }

    fun addQuickBucketProfile(
        alias: String,
        bucketName: String,
        endpoint: String,
        rootPrefix: String,
        onDone: (Boolean, String) -> Unit,
    ) {
        val cleanBucket = bucketName.trim()
        if (cleanBucket.isEmpty()) {
            onDone(false, "Bucket 名称不能为空")
            return
        }
        val profile = settingsStore.upsertBucketProfile(
            profileId = null,
            alias = alias,
            bucketName = cleanBucket,
            endpoint = endpoint,
            rootPrefix = rootPrefix,
            makeActive = true,
        )
        _selectedCloudFolder.value = null
        val updated = settingsStore.config.value
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), updated)

        if (!updated.hasCredentials) {
            onDone(true, "已添加「${profile.displayTitle}」，请继续填写 AccessKey")
            return
        }

        viewModelScope.launch {
            val res = ossClient.testConnection(updated)
            res.fold(
                onSuccess = { msg ->
                    onDone(true, msg)
                    refreshCloudAlbum()
                },
                onFailure = { err ->
                    onDone(false, err.message ?: "连接验证失败")
                },
            )
        }
    }

    fun removeBucketProfile(profileId: String) {
        val target = ossConfig.value.profiles.firstOrNull { it.id == profileId } ?: return
        settingsStore.deleteBucketProfile(profileId)
        _selectedCloudFolder.value = null
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), settingsStore.config.value)
        _events.tryEmit("已移除「${target.displayTitle}」（云端文件不受影响）")
    }

    fun autoDiscoverBuckets(
        akOverride: String? = null,
        skOverride: String? = null,
        onResult: (Boolean, String) -> Unit,
    ) {
        val cfg = ossConfig.value
        val ak = akOverride?.trim()?.takeIf { it.isNotEmpty() } ?: cfg.accessKeyId
        val sk = skOverride?.trim()?.takeIf { it.isNotEmpty() } ?: cfg.accessKeySecret
        if (ak.isEmpty() || sk.isEmpty()) {
            onResult(false, "请先输入 AccessKey ID 和 Secret")
            return
        }
        if (akOverride != null && skOverride != null) {
            settingsStore.updateAccessKeys(ak, sk)
        }
        viewModelScope.launch {
            val res = ossClient.listAccountBuckets(ak, sk, cfg.endpoint)
            res.fold(
                onSuccess = { pairs ->
                    if (pairs.isEmpty()) {
                        onResult(false, "该账号下暂未查询到 Bucket")
                    } else {
                        val added = settingsStore.importBuckets(pairs)
                        onResult(true, "共发现 ${pairs.size} 个空间，新增导入 $added 个")
                    }
                },
                onFailure = { err ->
                    onResult(false, err.message ?: "读取 Bucket 列表失败")
                },
            )
        }
    }

    fun refreshCloudAlbum() {
        val cfg = ossConfig.value
        if (!cfg.isConfigured) {
            _cloudError.value = "请先在「设置」页配置阿里云 OSS"
            return
        }
        if (_isRefreshingCloud.value) return
        val targetBucket = cfg.bucketName
        viewModelScope.launch {
            _isRefreshingCloud.value = true
            _cloudError.value = null
            try {
                val snapshot = ossClient.listCloudSnapshot(cfg)
                if (snapshot.discoveredFolders.isNotEmpty()) {
                    settingsStore.addCustomCloudFolders(targetBucket, snapshot.discoveredFolders)
                    _customFoldersVersion.value += 1
                }
                val knownMap = buildKnownTakenTimeMap(targetBucket)
                val remoteItems = enrichCloudItemTimestamps(snapshot.mediaItems, knownMap)
                mediaDao.replaceAllCloudObjects(targetBucket, remoteItems)
                val pairedCount = pairCloudLivePhotos(remoteItems).count { it.folderPath != FAVORITES_FOLDER }
                _events.tryEmit("已刷新：共 $pairedCount 项")
            } catch (e: Exception) {
                _cloudError.value = e.message ?: "刷新失败"
            } finally {
                _isRefreshingCloud.value = false
            }
        }
    }

    fun scanLocalAlbums() {
        if (_isScanningLocal.value) return
        viewModelScope.launch {
            _isScanningLocal.value = true
            try {
                val all = localScanner.scanAllMedia()
                val folders = localScanner.groupIntoFolders(all)
                _localFolders.value = folders
            } catch (e: Exception) {
                _events.tryEmit("扫描相册失败：${e.message}")
            } finally {
                _isScanningLocal.value = false
            }
        }
    }

    fun toggleFolderAutoBackup(relativePath: String, enabled: Boolean) {
        settingsStore.setFolderAutoBackup(relativePath, enabled)
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), settingsStore.config.value)
    }

    fun enableAllFoldersAutoBackup(enableAll: Boolean) {
        val target = if (enableAll) {
            _localFolders.value.map { it.relativePath }.toSet()
        } else {
            emptySet()
        }
        settingsStore.setAllAutoFolders(target)
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), settingsStore.config.value)
    }

    fun uploadSelectedItems(selectedIds: Set<Long>) {
        val cfg = ossConfig.value
        if (!cfg.isConfigured) {
            _events.tryEmit("请先在「设置」页配置阿里云 OSS")
            return
        }
        if (selectedIds.isEmpty()) return
        AlbumSyncWorker.enqueueSelectedUpload(
            getApplication(),
            cfg.activeProfileId,
            selectedIds,
        )
        _events.tryEmit("正在后台上传 ${selectedIds.size} 项至「${cfg.bucketName}」")
    }

    fun triggerImmediateAutoSync() {
        val cfg = ossConfig.value
        if (!cfg.isConfigured) {
            _events.tryEmit("请先在「设置」页配置阿里云 OSS")
            return
        }
        if (cfg.selectedAutoFolders.isEmpty()) {
            _events.tryEmit("请先打开至少一个相册目录的自动备份开关")
            return
        }
        AlbumSyncWorker.enqueueImmediateAutoSync(getApplication(), cfg.activeProfileId)
        _events.tryEmit("已开始向「${cfg.bucketName}」增量同步")
    }

    fun cancelRunningSync() {
        SyncStateBus.requestCancel()
        _events.tryEmit("正在暂停（已传分片保留断点）…")
    }

    fun saveOssCredentialsAndTest(
        profileId: String?,
        alias: String,
        endpoint: String,
        bucketName: String,
        accessKeyId: String,
        accessKeySecret: String,
        rootPrefix: String,
        onTestResult: (Boolean, String) -> Unit,
    ) {
        settingsStore.saveCredentialsAndActiveBucket(
            profileId = profileId,
            alias = alias,
            endpoint = endpoint,
            bucketName = bucketName,
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            rootPrefix = rootPrefix,
        )
        val updated = settingsStore.config.value
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), updated)

        viewModelScope.launch {
            val res = ossClient.testConnection(updated)
            res.fold(
                onSuccess = { msg ->
                    onTestResult(true, msg)
                    refreshCloudAlbum()
                },
                onFailure = { err ->
                    onTestResult(false, err.message ?: "连接失败")
                },
            )
        }
    }

    fun updateSyncPolicy(
        autoBackupEnabled: Boolean? = null,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        syncIntervalHours: Int? = null,
    ) {
        settingsStore.updateSyncPolicy(
            autoBackupEnabled = autoBackupEnabled,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            syncIntervalHours = syncIntervalHours,
        )
        AlbumSyncWorker.updatePeriodicSchedule(getApplication(), settingsStore.config.value)
    }

    /**
     * Downloads a photo/video (or BOTH `.jpg` + `.mp4` for paired vivo Live Photos!)
     * back to the exact original phone folder so vivo Album recognizes it as a native Live Photo.
     */
    fun downloadCloudItemToPhone(item: CloudDisplayItem) {
        val cfg = ossConfig.value
        viewModelScope.launch {
            val label = if (item.isPairedLivePhoto) "实况照片 ${item.fileName}" else item.fileName
            _events.tryEmit("正在下载 $label 到本机相册…")
            val primaryRes = ossClient.downloadToPhoneGallery(cfg, item.primary)
            val companion = item.companionLiveVideo
            val companionRes = companion?.let { ossClient.downloadToPhoneGallery(cfg, it) }

            if (primaryRes.isSuccess && (companionRes == null || companionRes.isSuccess)) {
                val msg = if (companion != null) {
                    "实况照片已完整还原至本机相册：${item.folderPath}${item.fileName}"
                } else {
                    primaryRes.getOrNull() ?: "已保存至本机相册"
                }
                _events.tryEmit(msg)
                scanLocalAlbums()
            } else {
                val err = primaryRes.exceptionOrNull()?.message
                    ?: companionRes?.exceptionOrNull()?.message
                    ?: "下载失败"
                _events.tryEmit(err)
            }
        }
    }

    private suspend fun navigateBackIfCurrentFolderEmptied(bucketName: String) {
        val currentFilter = _selectedCloudFolder.value ?: return
        val allRemaining = pairCloudLivePhotos(mediaDao.getCloudObjectsForBucket(bucketName))
        val remainingInCurrent = when (currentFilter) {
            FAVORITES_FOLDER -> allRemaining.count { it.folderPath == FAVORITES_FOLDER }
            FILTER_LIVE_PHOTOS -> allRemaining.count { it.folderPath != FAVORITES_FOLDER && it.isPairedLivePhoto }
            FILTER_VIDEOS -> allRemaining.count { it.folderPath != FAVORITES_FOLDER && it.isVideo }
            else -> allRemaining.count { it.folderPath == currentFilter }
        }
        if (remainingInCurrent == 0) {
            _viewerInitialIndex.value = null
            _selectedCloudFolder.value = null
            if (allRemaining.isNotEmpty()) {
                _events.tryEmit("当前相册已清空，已自动返回「全部」页面")
            }
        }
    }

    fun deleteCloudItem(item: CloudDisplayItem, onDeleted: () -> Unit = {}) {
        val cfg = ossConfig.value
        val wasLastItemInView = filteredCloudObjects.value.size <= 1
        viewModelScope.launch {
            try {
                val res = ossClient.deleteCloudObject(cfg, item.primary.objectKey)
                val comp = item.companionLiveVideo
                if (comp != null) {
                    ossClient.deleteCloudObject(cfg, comp.objectKey)
                }
                res.fold(
                    onSuccess = {
                        if (wasLastItemInView) {
                            // Close viewer BEFORE DB emission empties the list so Pager never renders 0 items
                            _viewerInitialIndex.value = null
                            onDeleted()
                        }
                        val keysToDelete = buildList {
                            add(item.primary.objectKey)
                            comp?.let { add(it.objectKey) }
                        }
                        withContext(Dispatchers.IO) {
                            mediaDao.deleteCloudObjectsBatch(item.bucketName, keysToDelete)
                            mediaDao.deleteSyncedByKeysBatch(item.bucketName, keysToDelete)
                        }
                        navigateBackIfCurrentFolderEmptied(item.bucketName)
                        _events.tryEmit("已从云端删除：${item.fileName}")
                        if (!wasLastItemInView) {
                            onDeleted()
                        }
                    },
                    onFailure = { err ->
                        _events.tryEmit(err.message ?: "删除失败")
                    },
                )
            } catch (e: Exception) {
                _events.tryEmit("删除失败：${e.message ?: "未知异常"}")
            }
        }
    }

    fun batchDownloadCloudItems(items: List<CloudDisplayItem>, onStarted: () -> Unit = {}) {
        if (items.isEmpty()) return
        if (_batchCloudOpState.value.isRunning) {
            _events.tryEmit("当前已有批量任务正在执行")
            return
        }
        val cfg = ossConfig.value
        onStarted()
        batchOpJob = viewModelScope.launch {
            _batchCloudOpState.value = BatchCloudOpState(
                isRunning = true,
                actionLabel = "下载中",
                totalCount = items.size,
            )
            var okCount = 0
            var failCount = 0
            try {
                for ((idx, item) in items.withIndex()) {
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        currentFileName = item.fileName,
                        processedCount = idx,
                    )
                    val res1 = ossClient.downloadToPhoneGallery(cfg, item.primary)
                    val res2 = item.companionLiveVideo?.let { ossClient.downloadToPhoneGallery(cfg, it) }
                    if (res1.isSuccess && (res2 == null || res2.isSuccess)) okCount++ else failCount++
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        processedCount = idx + 1,
                        successCount = okCount,
                        failedCount = failCount,
                    )
                }
                scanLocalAlbums()
                _events.tryEmit(
                    "批量下载完成：已还原 $okCount 项至本机相册" +
                        if (failCount > 0) "，失败 $failCount 项" else ""
                )
            } finally {
                _batchCloudOpState.value = BatchCloudOpState()
            }
        }
    }

    fun batchDeleteCloudItems(items: List<CloudDisplayItem>, onStarted: () -> Unit = {}) {
        if (items.isEmpty()) return
        if (_batchCloudOpState.value.isRunning) {
            _events.tryEmit("当前已有批量任务正在执行")
            return
        }
        val cfg = ossConfig.value
        val snapshot = items.toList()
        _viewerInitialIndex.value = null
        onStarted()
        batchOpJob = viewModelScope.launch {
            _batchCloudOpState.value = BatchCloudOpState(
                isRunning = true,
                actionLabel = "删除中",
                totalCount = snapshot.size,
            )
            var okCount = 0
            var failCount = 0
            val deletedKeysByBucket = HashMap<String, MutableList<String>>()
            try {
                for ((idx, item) in snapshot.withIndex()) {
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        currentFileName = item.fileName,
                        processedCount = idx,
                    )
                    val res1 = ossClient.deleteCloudObject(cfg, item.primary.objectKey)
                    val comp = item.companionLiveVideo
                    if (comp != null) {
                        ossClient.deleteCloudObject(cfg, comp.objectKey)
                    }
                    if (res1.isSuccess) {
                        deletedKeysByBucket
                            .getOrPut(item.bucketName) { mutableListOf() }
                            .add(item.primary.objectKey)
                        if (comp != null) {
                            deletedKeysByBucket
                                .getOrPut(comp.bucketName) { mutableListOf() }
                                .add(comp.objectKey)
                        }
                        okCount++
                    } else {
                        failCount++
                    }
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        processedCount = idx + 1,
                        successCount = okCount,
                        failedCount = failCount,
                    )
                }
                _events.tryEmit(
                    "已从云端删除 $okCount 项" + if (failCount > 0) "，失败 $failCount 项" else ""
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit("批量删除中断：${e.message ?: "未知异常"}")
            } finally {
                if (deletedKeysByBucket.isNotEmpty()) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        for ((bucket, keys) in deletedKeysByBucket) {
                            keys.chunked(200).forEach { chunk ->
                                mediaDao.deleteCloudObjectsBatch(bucket, chunk)
                                mediaDao.deleteSyncedByKeysBatch(bucket, chunk)
                            }
                        }
                        navigateBackIfCurrentFolderEmptied(cfg.bucketName)
                    }
                }
                _batchCloudOpState.value = BatchCloudOpState()
            }
        }
    }

    fun cancelBatchCloudOp() {
        batchOpJob?.cancel()
        batchOpJob = null
        val cur = _batchCloudOpState.value
        _batchCloudOpState.value = BatchCloudOpState()
        if (cur.isRunning) {
            _events.tryEmit("已取消（已完成 ${cur.successCount}/${cur.totalCount}）")
        }
    }

    /**
     * Creates a new cloud folder on OSS (`<folder>/.oss_folder_keep`) and persists it immediately.
     */
    fun createNewCloudFolder(
        rawFolderName: String,
        selectAfterCreate: Boolean = true,
        onDone: (Boolean, String) -> Unit = { _, _ -> },
    ) {
        val cfg = ossConfig.value
        if (!cfg.isConfigured) {
            _events.tryEmit("请先配置阿里云 OSS")
            onDone(false, "")
            return
        }
        viewModelScope.launch {
            val res = ossClient.createCloudFolder(cfg, rawFolderName)
            res.fold(
                onSuccess = { normalizedFolder ->
                    settingsStore.addCustomCloudFolders(cfg.bucketName, listOf(normalizedFolder))
                    _customFoldersVersion.value += 1
                    if (selectAfterCreate) {
                        _selectedCloudFolder.value = normalizedFolder
                    }
                    val shortName = normalizedFolder.trimEnd('/')
                    _events.tryEmit("已新建文件夹「$shortName」")
                    onDone(true, normalizedFolder)
                },
                onFailure = { err ->
                    val msg = err.message ?: "新建文件夹失败"
                    _events.tryEmit(msg)
                    onDone(false, msg)
                },
            )
        }
    }

    /**
     * Toggles ★ Star/Favorite on a photo/Live Photo/video and syncs it directly with OSS `收藏/` folder!
     */
    fun toggleFavorite(item: CloudDisplayItem) {
        val cfg = ossConfig.value
        if (!cfg.isConfigured) return
        viewModelScope.launch {
            val makeFav = !item.isFavorite
            val wasLastInFavFolder = !makeFav &&
                _selectedCloudFolder.value == FAVORITES_FOLDER &&
                filteredCloudObjects.value.size <= 1
            if (wasLastInFavFolder) {
                _viewerInitialIndex.value = null
            }
            val ok = setSingleItemFavoriteInternal(cfg, item, makeFav)
            if (ok) {
                if (!makeFav) {
                    navigateBackIfCurrentFolderEmptied(cfg.bucketName)
                }
                _events.tryEmit(
                    if (makeFav) "★ 已收藏并同步至「收藏」文件夹" else "已取消收藏"
                )
            } else {
                _events.tryEmit(if (makeFav) "收藏同步失败" else "取消收藏失败")
            }
        }
    }

    fun batchSetFavorite(
        items: List<CloudDisplayItem>,
        makeFavorite: Boolean,
        onStarted: () -> Unit = {},
    ) {
        if (items.isEmpty()) return
        if (_batchCloudOpState.value.isRunning) {
            _events.tryEmit("当前已有批量任务正在执行")
            return
        }
        val cfg = ossConfig.value
        onStarted()
        batchOpJob = viewModelScope.launch {
            _batchCloudOpState.value = BatchCloudOpState(
                isRunning = true,
                actionLabel = if (makeFavorite) "收藏同步中" else "取消收藏中",
                totalCount = items.size,
            )
            var okCount = 0
            try {
                for ((idx, item) in items.withIndex()) {
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        currentFileName = item.fileName,
                        processedCount = idx,
                    )
                    if (setSingleItemFavoriteInternal(cfg, item, makeFavorite)) {
                        okCount++
                    }
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        processedCount = idx + 1,
                        successCount = okCount,
                    )
                }
                _events.tryEmit(
                    if (makeFavorite) "★ 已将 $okCount 项同步至「收藏」文件夹"
                    else "已将 $okCount 项移出「收藏」"
                )
            } finally {
                _batchCloudOpState.value = BatchCloudOpState()
            }
        }
    }

    private suspend fun setSingleItemFavoriteInternal(
        cfg: OssConfig,
        item: CloudDisplayItem,
        makeFavorite: Boolean,
    ): Boolean {
        val bucket = cfg.bucketName
        val favPrimaryKey = ossClient.buildObjectKey(cfg.rootPrefix, FAVORITES_FOLDER, item.fileName)
        val comp = item.companionLiveVideo
        val favCompKey = comp?.let {
            ossClient.buildObjectKey(cfg.rootPrefix, FAVORITES_FOLDER, it.fileName)
        }

        if (makeFavorite) {
            if (item.folderPath == FAVORITES_FOLDER) return true
            val res1 = ossClient.copyCloudObjectServerSide(cfg, item.primary.objectKey, favPrimaryKey)
            if (res1.isFailure) return false
            val res2 = if (comp != null && favCompKey != null) {
                ossClient.copyCloudObjectServerSide(cfg, comp.objectKey, favCompKey)
            } else null

            val toInsert = mutableListOf(
                item.primary.copy(
                    objectKey = favPrimaryKey,
                    folderPath = FAVORITES_FOLDER,
                    eTag = res1.getOrNull()?.ifBlank { item.primary.eTag } ?: item.primary.eTag,
                )
            )
            if (comp != null && favCompKey != null && res2?.isSuccess == true) {
                toInsert.add(
                    comp.copy(
                        objectKey = favCompKey,
                        folderPath = FAVORITES_FOLDER,
                        eTag = res2.getOrNull()?.ifBlank { comp.eTag } ?: comp.eTag,
                    )
                )
            }
            mediaDao.insertCloudObjects(toInsert)
            return true
        } else {
            // Safety check: ensure we only delete the `收藏/` mirror if an original exists in another folder,
            // otherwise move it out to `DCIM/Camera/` so the user never loses their only copy!
            val allInBucket = mediaDao.getCloudObjectsForBucket(bucket)
            val hasOriginalOutsideFav = allInBucket.any {
                it.folderPath != FAVORITES_FOLDER &&
                    it.fileName.equals(item.fileName, ignoreCase = true)
            }
            return if (hasOriginalOutsideFav) {
                val delRes = ossClient.deleteCloudObject(cfg, favPrimaryKey)
                if (favCompKey != null) {
                    ossClient.deleteCloudObject(cfg, favCompKey)
                }
                if (delRes.isSuccess) {
                    mediaDao.deleteCloudObject(bucket, favPrimaryKey)
                    if (favCompKey != null) {
                        mediaDao.deleteCloudObject(bucket, favCompKey)
                    }
                    true
                } else {
                    false
                }
            } else {
                // Only copy exists inside `收藏/` -> move safely to `DCIM/Camera/` instead of deleting!
                val safeFolder = "DCIM/Camera/"
                val destPrimaryKey = ossClient.buildObjectKey(cfg.rootPrefix, safeFolder, item.fileName)
                val mv1 = ossClient.moveCloudObjectServerSide(cfg, favPrimaryKey, destPrimaryKey)
                if (mv1.isFailure) return false
                mediaDao.deleteCloudObject(bucket, favPrimaryKey)
                val inserted = mutableListOf(
                    item.primary.copy(
                        objectKey = destPrimaryKey,
                        folderPath = safeFolder,
                    )
                )
                if (comp != null && favCompKey != null) {
                    val destCompKey = ossClient.buildObjectKey(cfg.rootPrefix, safeFolder, comp.fileName)
                    if (ossClient.moveCloudObjectServerSide(cfg, favCompKey, destCompKey).isSuccess) {
                        mediaDao.deleteCloudObject(bucket, favCompKey)
                        inserted.add(comp.copy(objectKey = destCompKey, folderPath = safeFolder))
                    }
                }
                mediaDao.insertCloudObjects(inserted)
                true
            }
        }
    }

    /**
     * Zero-traffic server-side Move or Copy of selected cloud photos/Live Photos/videos into target folder.
     */
    fun moveOrCopyCloudItems(
        items: List<CloudDisplayItem>,
        rawTargetFolder: String,
        isMove: Boolean,
        onStarted: () -> Unit = {},
    ) {
        if (items.isEmpty()) return
        if (_batchCloudOpState.value.isRunning) {
            _events.tryEmit("当前已有批量任务正在执行")
            return
        }
        val cleanTarget = rawTargetFolder.trim().replace('\\', '/').trim('/')
        if (cleanTarget.isEmpty()) {
            _events.tryEmit("目标文件夹不能为空")
            return
        }
        val targetFolder = "$cleanTarget/"
        val cfg = ossConfig.value
        settingsStore.addCustomCloudFolders(cfg.bucketName, listOf(targetFolder))
        _customFoldersVersion.value += 1
        onStarted()

        batchOpJob = viewModelScope.launch {
            val actionVerb = if (isMove) "移动" else "复制"
            _batchCloudOpState.value = BatchCloudOpState(
                isRunning = true,
                actionLabel = "${actionVerb}中",
                totalCount = items.size,
            )
            var okCount = 0
            var failCount = 0
            try {
                for ((idx, item) in items.withIndex()) {
                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        currentFileName = item.fileName,
                        processedCount = idx,
                    )
                    if (item.folderPath == targetFolder) {
                        okCount++
                        continue
                    }
                    val destPrimaryKey = if (targetFolder == "根目录/") {
                        ossClient.buildObjectKey(cfg.rootPrefix, "", item.fileName)
                    } else {
                        ossClient.buildObjectKey(cfg.rootPrefix, targetFolder, item.fileName)
                    }
                    val comp = item.companionLiveVideo
                    val destCompKey = comp?.let {
                        if (targetFolder == "根目录/") {
                            ossClient.buildObjectKey(cfg.rootPrefix, "", it.fileName)
                        } else {
                            ossClient.buildObjectKey(cfg.rootPrefix, targetFolder, it.fileName)
                        }
                    }

                    val res1 = if (isMove) {
                        ossClient.moveCloudObjectServerSide(cfg, item.primary.objectKey, destPrimaryKey)
                    } else {
                        ossClient.copyCloudObjectServerSide(cfg, item.primary.objectKey, destPrimaryKey)
                    }

                    val res2 = if (res1.isSuccess && comp != null && destCompKey != null) {
                        if (isMove) {
                            ossClient.moveCloudObjectServerSide(cfg, comp.objectKey, destCompKey)
                        } else {
                            ossClient.copyCloudObjectServerSide(cfg, comp.objectKey, destCompKey)
                        }
                    } else null

                    if (res1.isSuccess && (res2 == null || res2.isSuccess)) {
                        if (isMove) {
                            mediaDao.deleteCloudObject(item.bucketName, item.primary.objectKey)
                            mediaDao.deleteSyncedByKey(item.bucketName, item.primary.objectKey)
                            if (comp != null) {
                                mediaDao.deleteCloudObject(comp.bucketName, comp.objectKey)
                                mediaDao.deleteSyncedByKey(comp.bucketName, comp.objectKey)
                            }
                        }
                        val inserted = mutableListOf(
                            item.primary.copy(
                                objectKey = destPrimaryKey,
                                folderPath = targetFolder,
                                eTag = res1.getOrNull()?.ifBlank { item.primary.eTag } ?: item.primary.eTag,
                            )
                        )
                        if (comp != null && destCompKey != null) {
                            inserted.add(
                                comp.copy(
                                    objectKey = destCompKey,
                                    folderPath = targetFolder,
                                    eTag = res2?.getOrNull()?.ifBlank { comp.eTag } ?: comp.eTag,
                                )
                            )
                        }
                        mediaDao.insertCloudObjects(inserted)
                        okCount++
                    } else {
                        failCount++
                    }

                    _batchCloudOpState.value = _batchCloudOpState.value.copy(
                        processedCount = idx + 1,
                        successCount = okCount,
                        failedCount = failCount,
                    )
                }
                val shortFolder = targetFolder.trimEnd('/')
                if (isMove) {
                    navigateBackIfCurrentFolderEmptied(cfg.bucketName)
                }
                _events.tryEmit(
                    "已${actionVerb} $okCount 项至「$shortFolder」" +
                        if (failCount > 0) "，失败 $failCount 项" else ""
                )
            } finally {
                _batchCloudOpState.value = BatchCloudOpState()
            }
        }
    }

    /**
     * Renames a cloud photo/video (and its paired Live Photo `.mp4` + `收藏/` mirror if present!).
     */
    fun renameCloudItem(
        item: CloudDisplayItem,
        newNameInput: String,
        onDone: (Boolean) -> Unit = {},
    ) {
        val cfg = ossConfig.value
        val cleanedStem = newNameInput
            .trim()
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .substringBeforeLast('.', newNameInput.trim())
            .trim()
        if (cleanedStem.isEmpty()) {
            _events.tryEmit("文件名不能为空")
            onDone(false)
            return
        }
        val origExt = item.fileName.substringAfterLast('.', "")
        val newPrimaryName = if (origExt.isNotEmpty()) "$cleanedStem.$origExt" else cleanedStem
        if (newPrimaryName == item.fileName) {
            onDone(true)
            return
        }

        viewModelScope.launch {
            val relDir = if (item.folderPath == "根目录/") "" else item.folderPath
            val newPrimaryKey = ossClient.buildObjectKey(cfg.rootPrefix, relDir, newPrimaryName)
            val mv1 = ossClient.moveCloudObjectServerSide(cfg, item.primary.objectKey, newPrimaryKey)
            if (mv1.isFailure) {
                _events.tryEmit(mv1.exceptionOrNull()?.message ?: "重命名失败")
                onDone(false)
                return@launch
            }
            mediaDao.deleteCloudObject(item.bucketName, item.primary.objectKey)
            val inserted = mutableListOf(
                item.primary.copy(
                    objectKey = newPrimaryKey,
                    fileName = newPrimaryName,
                    eTag = mv1.getOrNull()?.ifBlank { item.primary.eTag } ?: item.primary.eTag,
                )
            )

            val comp = item.companionLiveVideo
            if (comp != null) {
                val compExt = comp.fileName.substringAfterLast('.', "mp4")
                val newCompName = "$cleanedStem.$compExt"
                val newCompKey = ossClient.buildObjectKey(cfg.rootPrefix, relDir, newCompName)
                val mv2 = ossClient.moveCloudObjectServerSide(cfg, comp.objectKey, newCompKey)
                if (mv2.isSuccess) {
                    mediaDao.deleteCloudObject(comp.bucketName, comp.objectKey)
                    inserted.add(
                        comp.copy(
                            objectKey = newCompKey,
                            fileName = newCompName,
                            eTag = mv2.getOrNull()?.ifBlank { comp.eTag } ?: comp.eTag,
                        )
                    )
                }
            }

            // Keep `收藏/` mirror synchronized if starred from another folder
            if (item.isFavorite && item.folderPath != FAVORITES_FOLDER) {
                val oldFavKey = ossClient.buildObjectKey(cfg.rootPrefix, FAVORITES_FOLDER, item.fileName)
                val newFavKey = ossClient.buildObjectKey(cfg.rootPrefix, FAVORITES_FOLDER, newPrimaryName)
                if (ossClient.moveCloudObjectServerSide(cfg, oldFavKey, newFavKey).isSuccess) {
                    mediaDao.deleteCloudObject(item.bucketName, oldFavKey)
                    inserted.add(
                        item.primary.copy(
                            objectKey = newFavKey,
                            folderPath = FAVORITES_FOLDER,
                            fileName = newPrimaryName,
                        )
                    )
                }
            }

            mediaDao.insertCloudObjects(inserted)
            _events.tryEmit("已重命名为：$newPrimaryName")
            onDone(true)
        }
    }

    /**
     * Native system share chooser (WeChat / Moments / QQ / AirDrop / System Apps) for 1 or multiple cloud items.
     */
    fun shareCloudItems(items: List<CloudDisplayItem>) {
        if (items.isEmpty()) return
        val cfg = ossConfig.value
        val app = getApplication<Application>()
        viewModelScope.launch {
            _events.tryEmit("正在准备分享文件…")
            try {
                val uris = ArrayList<Uri>(items.size)
                var hasVideo = false
                var hasImage = false
                for (item in items.take(18)) {
                    val localUri = resolveLocalMediaUri(item.primary)
                    val shareUri = if (localUri != null && withContext(Dispatchers.IO) { isLocalUriReadable(localUri) }) {
                        localUri
                    } else {
                        if (localUri != null) markLocalUriFailed(item.primary.objectKey)
                        val file = ossClient.prepareShareableFile(
                            config = cfg,
                            objectKey = item.primary.objectKey,
                            fileName = item.fileName,
                            eTag = item.primary.eTag,
                            expectedSizeBytes = item.primary.sizeBytes,
                        )
                        FileProvider.getUriForFile(
                            app,
                            "${app.packageName}.fileprovider",
                            file,
                        )
                    }
                    uris.add(shareUri)
                    if (item.isVideo) hasVideo = true else hasImage = true
                }
                val mime = when {
                    hasVideo && hasImage -> "*/*"
                    hasVideo -> "video/*"
                    else -> "image/*"
                }
                val shareIntent = if (uris.size == 1) {
                    Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uris.first())
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = mime
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                val chooser = Intent.createChooser(shareIntent, "分享照片与视频").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(chooser)
            } catch (e: Exception) {
                _events.tryEmit("分享失败：${e.message}")
            }
        }
    }

    /**
     * Sets a cloud photo as phone wallpaper via Android system wallpaper cropper/setter.
     */
    fun setCloudItemAsWallpaper(item: CloudDisplayItem) {
        if (item.isVideo) return
        val cfg = ossConfig.value
        val app = getApplication<Application>()
        viewModelScope.launch {
            _events.tryEmit("正在准备原图壁纸…")
            try {
                val localUri = resolveLocalMediaUri(item.primary)
                val uri = if (localUri != null && withContext(Dispatchers.IO) { isLocalUriReadable(localUri) }) {
                    localUri
                } else {
                    if (localUri != null) markLocalUriFailed(item.primary.objectKey)
                    val file = ossClient.prepareShareableFile(
                        config = cfg,
                        objectKey = item.primary.objectKey,
                        fileName = item.fileName,
                        eTag = item.primary.eTag,
                        expectedSizeBytes = item.primary.sizeBytes,
                    )
                    FileProvider.getUriForFile(
                        app,
                        "${app.packageName}.fileprovider",
                        file,
                    )
                }
                val wallIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
                    setDataAndType(uri, "image/*")
                    putExtra("mimeType", "image/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(wallIntent, "设为壁纸").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(chooser)
            } catch (e: Exception) {
                _events.tryEmit("无法调用系统壁纸设置：${e.message}")
            }
        }
    }

    /**
     * Native system share chooser for local MediaStore items directly from the Local Albums tab.
     */
    fun shareLocalItems(items: List<LocalMediaItem>) {
        if (items.isEmpty()) return
        val app = getApplication<Application>()
        val uris = ArrayList<Uri>(items.map { it.contentUri })
        val hasVideo = items.any { it.isVideo }
        val hasImage = items.any { !it.isVideo }
        val mime = when {
            hasVideo && hasImage -> "*/*"
            hasVideo -> "video/*"
            else -> "image/*"
        }
        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(shareIntent, "分享本机照片与视频").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(chooser)
    }

    private fun readCachedMotionProbe(cacheKey: String): MotionPhotoProbeResult? {
        motionProbeMemoryCache[cacheKey]?.let { return it }
        val raw = motionProbePrefs.getString(cacheKey, null) ?: return null
        val parsed = when {
            raw == "0" -> MotionPhotoProbeResult(isMotionPhoto = false, tailVideoLength = null)
            raw == "1" -> MotionPhotoProbeResult(isMotionPhoto = true, tailVideoLength = null)
            raw.startsWith("1:") -> MotionPhotoProbeResult(
                isMotionPhoto = true,
                tailVideoLength = raw.removePrefix("1:").toLongOrNull(),
            )
            else -> null
        } ?: return null
        motionProbeMemoryCache[cacheKey] = parsed
        return parsed
    }

    private fun saveCachedMotionProbe(cacheKey: String, result: MotionPhotoProbeResult) {
        motionProbeMemoryCache[cacheKey] = result
        val encoded = when {
            !result.isMotionPhoto -> "0"
            result.tailVideoLength != null -> "1:${result.tailVideoLength}"
            else -> "1"
        }
        motionProbePrefs.edit().putString(cacheKey, encoded).apply()
    }

    /**
     * Lightweight header-only Motion Photo probe (max 256 KB Range GET, cached by bucket+key+eTag).
     * Never downloads full original images during viewer swipes.
     */
    suspend fun probeSingleFileMotionPhoto(item: CloudObjectEntity): MotionPhotoProbeResult {
        if (item.isVideo || !MotionPhotoHelper.isCandidateFileName(item.fileName)) {
            return MotionPhotoProbeResult(isMotionPhoto = false)
        }
        val probeKey = CacheKeyUtils.motionProbeCacheKey(item.bucketName, item.objectKey, item.eTag)
        readCachedMotionProbe(probeKey)?.let { return it }

        // 1. Check local MediaStore URI first (0 network traffic)
        val localUri = resolveLocalMediaUri(item)
        if (localUri != null) {
            val localProbe = MotionPhotoHelper.probeLocalUri(getApplication(), localUri)
            if (localProbe != null) {
                saveCachedMotionProbe(probeKey, localProbe)
                return localProbe
            } else {
                markLocalUriFailed(item.objectKey)
            }
        }

        // 2. Check already-cached original file (0 network traffic)
        val cachedOriginal = getCachedOriginalFile(item)
        if (cachedOriginal != null) {
            val cachedProbe = MotionPhotoHelper.probeLocalFile(cachedOriginal)
            saveCachedMotionProbe(probeKey, cachedProbe)
            return cachedProbe
        }

        // 3. Lightweight 256 KB Range GET of XMP header
        val originalUrl = getOriginalUrl(item) ?: return MotionPhotoProbeResult(isMotionPhoto = false)
        val headerBytes = ossClient.fetchRangeBytes(
            presignedUrl = originalUrl,
            start = 0L,
            endInclusive = (MotionPhotoHelper.HEADER_PROBE_BYTES - 1).toLong(),
        ) ?: return MotionPhotoProbeResult(isMotionPhoto = false)

        val result = MotionPhotoHelper.probeHeaderBytes(headerBytes)
        saveCachedMotionProbe(probeKey, result)
        return result
    }

    /**
     * On-demand extraction of a single-file Motion Photo's embedded MP4 tail segment.
     * Called ONLY when the user explicitly clicks/long-presses to play a confirmed Motion Photo.
     */
    suspend fun resolveSingleFileMotionVideo(
        item: CloudObjectEntity,
        probe: MotionPhotoProbeResult,
    ): File? {
        if (item.isVideo || !probe.isMotionPhoto) return null
        val app = getApplication<Application>()
        val cacheKey = CacheKeyUtils.motionProbeCacheKey(item.bucketName, item.objectKey, item.eTag)

        // 1. Reuse already-extracted motion video cache
        MotionPhotoHelper.getCachedMotionVideoFile(app, cacheKey)?.let { return it }

        // 2. Extract from local MediaStore URI (0 network traffic)
        val localUri = resolveLocalMediaUri(item)
        if (localUri != null) {
            val fromLocal = MotionPhotoHelper.extractEmbeddedVideoFromUri(app, localUri, cacheKey)
            if (fromLocal != null) return fromLocal
        }

        // 3. Extract from already-cached original file (0 network traffic)
        val cachedOriginal = getCachedOriginalFile(item)
        if (cachedOriginal != null) {
            val fromCached = MotionPhotoHelper.extractEmbeddedVideoIfPresent(app, cachedOriginal, cacheKey)
            if (fromCached != null) return fromCached
        }

        // 4. Tail-only HTTP Range fetch for the embedded MP4 segment
        val tailLen = probe.tailVideoLength
        val originalUrl = getOriginalUrl(item)
        if (tailLen != null && item.sizeBytes > 0L && !originalUrl.isNullOrBlank()) {
            val tailRange = MotionPhotoHelper.calculateTailByteRange(item.sizeBytes, tailLen)
            if (tailRange != null) {
                val outFile = MotionPhotoHelper.motionVideoCacheFile(app, cacheKey)
                val ok = ossClient.downloadRangeToFile(
                    presignedUrl = originalUrl,
                    start = tailRange.first,
                    endInclusive = tailRange.last,
                    targetFile = outFile,
                )
                if (ok && MotionPhotoHelper.isValidMp4File(outFile)) {
                    return outFile
                } else {
                    outFile.delete()
                }
            }
        }

        // 5. Safe fallback when header couldn't pinpoint offset or tail check failed
        return try {
            val fullFile = ossClient.downloadToCacheFile(
                config = ossConfig.value,
                objectKey = item.objectKey,
                eTag = item.eTag,
                expectedSizeBytes = item.sizeBytes,
            )
            MotionPhotoHelper.extractEmbeddedVideoIfPresent(app, fullFile, cacheKey)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Inspects detailed EXIF camera device, lens, aperture/shutter/ISO, and GPS location address.
     */
    suspend fun loadMediaDetails(item: CloudDisplayItem, hasEmbeddedLive: Boolean): MediaDetailedInfo {
        val localUri = resolveLocalMediaUri(item.primary)
        val cachedOriginal = getCachedOriginalFile(item.primary)
        return MediaInspector.inspectCloudMedia(
            context = getApplication(),
            fileName = item.fileName,
            bucketName = item.bucketName,
            objectKey = item.objectKey,
            isVideo = item.isVideo,
            isLivePhoto = item.isPairedLivePhoto || hasEmbeddedLive,
            companionVideoName = item.companionLiveVideo?.fileName,
            primarySizeBytes = item.primary.sizeBytes,
            companionSizeBytes = item.companionLiveVideo?.sizeBytes ?: 0L,
            fallbackTakenMillis = item.takenAtMillis,
            presignedOriginalUrl = getOriginalUrl(item.primary),
            presignedImageInfoUrl = getImageInfoUrl(item.primary),
            localUri = localUri,
            existingCachedFile = cachedOriginal,
            onLocalUriFailed = { markLocalUriFailed(item.primary.objectKey) },
        )
    }

    fun clearFailedLogs() {
        val bucket = ossConfig.value.bucketName
        if (bucket.isBlank()) return
        viewModelScope.launch {
            mediaDao.clearFailedRecords(bucket)
            _events.tryEmit("已清理失败记录")
        }
    }

    fun checkForAppUpdate(manualTrigger: Boolean) {
        val cfg = ossConfig.value
        if (!manualTrigger && autoCheckedSession) return
        if (_isCheckingUpdate.value) return

        if (!manualTrigger) autoCheckedSession = true

        viewModelScope.launch {
            _isCheckingUpdate.value = true
            try {
                val ossRes = if (cfg.isConfigured) ossClient.fetchRemoteAppUpdate(cfg) else Result.success(null)
                val ghRes = ossClient.fetchGitHubLatestReleaseUpdate()

                val ossCandidate = ossRes.getOrNull()?.takeIf { isRemoteUpdateNewer(it) }
                val ghCandidate = ghRes.getOrNull()?.takeIf { isRemoteUpdateNewer(it) }

                // Prefer higher semantic version; if tied, prefer OSS for fastest domestic CDN speed
                val chosenUpdate = when {
                    ossCandidate != null && ghCandidate != null -> {
                        if (OssDirectClient.compareSemanticVersions(
                                ghCandidate.versionName,
                                ossCandidate.versionName,
                            ) > 0
                        ) {
                            ghCandidate
                        } else {
                            ossCandidate
                        }
                    }
                    ossCandidate != null -> ossCandidate
                    ghCandidate != null -> ghCandidate
                    else -> null
                }

                if (chosenUpdate != null) {
                    _updateUiState.value = AppUpdateUiState(availableUpdate = chosenUpdate)
                } else if (manualTrigger) {
                    val bothFailed = (!cfg.isConfigured || ossRes.isFailure) && ghRes.isFailure
                    if (bothFailed) {
                        val errMsg = ghRes.exceptionOrNull()?.message
                            ?: ossRes.exceptionOrNull()?.message
                            ?: "检查更新失败"
                        _events.tryEmit(errMsg)
                    } else {
                        _events.tryEmit("已是最新版本 v${BuildConfig.VERSION_NAME}")
                    }
                }
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    private fun isRemoteUpdateNewer(remote: RemoteAppUpdateInfo): Boolean {
        val semverCmp = OssDirectClient.compareSemanticVersions(
            remote.versionName,
            BuildConfig.VERSION_NAME,
        )
        if (semverCmp > 0) return true
        if (semverCmp < 0) return false
        // Same versionName: only treat as newer if explicit OSS integer versionCode is strictly higher
        return remote.directDownloadUrl == null && remote.versionCode > BuildConfig.VERSION_CODE
    }

    fun startAppUpdateDownload() {
        val info = _updateUiState.value.availableUpdate ?: return
        if (_updateUiState.value.isDownloading) return
        val cfg = ossConfig.value

        viewModelScope.launch {
            _updateUiState.value = _updateUiState.value.copy(
                isDownloading = true,
                downloadPercent = 0,
                errorMessage = null,
            )
            val res = ossClient.downloadAppUpdateApk(cfg, info) { pct ->
                _updateUiState.value = _updateUiState.value.copy(downloadPercent = pct)
            }
            res.fold(
                onSuccess = { file ->
                    _updateUiState.value = _updateUiState.value.copy(
                        isDownloading = false,
                        downloadPercent = 100,
                        downloadedApkFile = file,
                    )
                },
                onFailure = { err ->
                    _updateUiState.value = _updateUiState.value.copy(
                        isDownloading = false,
                        errorMessage = err.message ?: "下载失败",
                    )
                },
            )
        }
    }

    fun dismissUpdateDialog() {
        if (_updateUiState.value.isDownloading) return
        _updateUiState.value = AppUpdateUiState()
    }

    companion object {
        const val FAVORITES_FOLDER = OssDirectClient.FAVORITES_FOLDER
        const val FILTER_LIVE_PHOTOS = "__FILTER_LIVE__"
        const val FILTER_VIDEOS = "__FILTER_VIDEOS__"
        private val LIVE_IMAGE_EXTS = setOf("jpg", "jpeg", "heic", "heif", "webp")

        fun pairCloudLivePhotos(rawList: List<CloudObjectEntity>): List<CloudDisplayItem> {
            val videoByFolderStem = HashMap<String, CloudObjectEntity>()
            for (obj in rawList) {
                if (!obj.isVideo) continue
                val ext = obj.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext != "mp4" && ext != "mov") continue
                if (obj.sizeBytes > 45L * 1024L * 1024L) continue
                val pairKey = LocalMediaScanner.buildPairKey(obj.folderPath, obj.fileName)
                videoByFolderStem.putIfAbsent(pairKey, obj)
            }

            if (videoByFolderStem.isEmpty()) {
                return rawList
                    .map { CloudDisplayItem(primary = it) }
                    .sortedWith(CLOUD_NEWEST_FIRST_COMPARATOR)
            }

            val consumedVideoKeys = HashSet<String>()
            val out = ArrayList<CloudDisplayItem>(rawList.size)

            for (obj in rawList) {
                if (!obj.isVideo) {
                    val ext = obj.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext in LIVE_IMAGE_EXTS) {
                        val pairKey = LocalMediaScanner.buildPairKey(obj.folderPath, obj.fileName)
                        val comp = videoByFolderStem[pairKey]
                        if (comp != null && consumedVideoKeys.add(comp.objectKey)) {
                            out.add(CloudDisplayItem(primary = obj, companionLiveVideo = comp))
                            continue
                        }
                    }
                    out.add(CloudDisplayItem(primary = obj))
                }
            }

            for (obj in rawList) {
                if (obj.isVideo && obj.objectKey !in consumedVideoKeys) {
                    out.add(CloudDisplayItem(primary = obj))
                }
            }

            out.sortWith(CLOUD_NEWEST_FIRST_COMPARATOR)
            return out
        }

        private val CLOUD_NEWEST_FIRST_COMPARATOR =
            compareByDescending<CloudDisplayItem> { it.takenAtMillis }
                .thenByDescending { it.primary.lastModifiedMillis }
                .thenByDescending { it.fileName }
    }
}
