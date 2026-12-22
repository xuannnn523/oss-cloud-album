package com.xuan.osscloudalbum.data.oss

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.alibaba.sdk.android.oss.ClientConfiguration
import com.alibaba.sdk.android.oss.ClientException
import com.alibaba.sdk.android.oss.OSS
import com.alibaba.sdk.android.oss.OSSClient
import com.alibaba.sdk.android.oss.ServiceException
import com.alibaba.sdk.android.oss.callback.OSSCompletedCallback
import com.alibaba.sdk.android.oss.common.HttpMethod
import com.alibaba.sdk.android.oss.common.auth.OSSPlainTextAKSKCredentialProvider
import com.alibaba.sdk.android.oss.model.CopyObjectRequest
import com.alibaba.sdk.android.oss.model.DeleteObjectRequest
import com.alibaba.sdk.android.oss.model.GeneratePresignedUrlRequest
import com.alibaba.sdk.android.oss.model.GetObjectRequest
import com.alibaba.sdk.android.oss.model.HeadObjectRequest
import com.alibaba.sdk.android.oss.model.ListBucketsRequest
import com.alibaba.sdk.android.oss.model.ListBucketsResult
import com.alibaba.sdk.android.oss.model.ListObjectsRequest
import com.alibaba.sdk.android.oss.model.ObjectMetadata
import com.alibaba.sdk.android.oss.model.PutObjectRequest
import com.alibaba.sdk.android.oss.model.PutObjectResult
import com.alibaba.sdk.android.oss.model.ResumableUploadRequest
import com.alibaba.sdk.android.oss.model.ResumableUploadResult
import com.xuan.osscloudalbum.data.db.CloudObjectEntity
import com.xuan.osscloudalbum.data.monitor.MeterInterceptor
import com.xuan.osscloudalbum.data.monitor.TrafficMeter
import com.xuan.osscloudalbum.data.prefs.OssConfig
import com.xuan.osscloudalbum.util.CacheKeyUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class RemoteAppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkObjectKey: String = "",
    val directDownloadUrl: String? = null,
    val updateSourceLabel: String = "阿里云 OSS",
    val apkSizeBytes: Long,
    val releaseNotes: String,
    val publishedAt: String,
)

class OssDirectClient internal constructor(
    private val appContext: Context,
    private val traffic: TrafficMeter,
) {

    @Volatile
    private var cachedKey: String? = null

    @Volatile
    private var cachedClient: OSS? = null

    private fun getOrCreateClient(config: OssConfig): OSS {
        val signature = "${config.bucketName}|${config.endpoint}|${config.accessKeyId}|${config.accessKeySecret}"
        val existing = cachedClient
        if (existing != null && cachedKey == signature) {
            return existing
        }
        synchronized(this) {
            val recheck = cachedClient
            if (recheck != null && cachedKey == signature) return recheck

            val bucket = config.bucketName
            val clientConfig = ClientConfiguration().apply {
                connectionTimeout = 30_000
                socketTimeout = 90_000
                maxConcurrentRequest = 6
                maxErrorRetry = 3
                // Mirror the SDK's default transport settings. Keep progress and checkpoint logic intact.
                okHttpClient = OkHttpClient.Builder()
                    .connectTimeout(connectionTimeout.toLong(), TimeUnit.MILLISECONDS)
                    .readTimeout(socketTimeout.toLong(), TimeUnit.MILLISECONDS)
                    .writeTimeout(socketTimeout.toLong(), TimeUnit.MILLISECONDS)
                    .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 6 })
                    .followRedirects(false).followSslRedirects(false)
                    .retryOnConnectionFailure(false)
                    .addNetworkInterceptor(MeterInterceptor({ bucket }, traffic::record))
                    .build()
            }
            @Suppress("DEPRECATION")
            val provider = OSSPlainTextAKSKCredentialProvider(
                config.accessKeyId,
                config.accessKeySecret,
            )
            val client = OSSClient(appContext, config.endpoint, provider, clientConfig)
            cachedKey = signature
            cachedClient = client
            return client
        }
    }

    fun buildObjectKey(rootPrefix: String, relativePath: String, displayName: String): String {
        val cleanPrefix = rootPrefix.trim().trim('/')
        val cleanRel = relativePath.trim().trim('/')
        val cleanName = displayName.trim().trim('/')
        return buildList {
            if (cleanPrefix.isNotEmpty()) add(cleanPrefix)
            if (cleanRel.isNotEmpty()) add(cleanRel)
            add(cleanName)
        }.joinToString("/")
    }

    fun stripRootPrefix(rootPrefix: String, objectKey: String): String {
        val cleanPrefix = rootPrefix.trim().trim('/')
        if (cleanPrefix.isEmpty()) return objectKey
        val prefixWithSlash = "$cleanPrefix/"
        return if (objectKey.startsWith(prefixWithSlash)) {
            objectKey.removePrefix(prefixWithSlash)
        } else {
            objectKey
        }
    }

    suspend fun testConnection(config: OssConfig): Result<String> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalArgumentException("请先完整填写 Endpoint、Bucket 和 AccessKey"))
        }
        try {
            val oss = getOrCreateClient(config)
            val req = ListObjectsRequest(config.bucketName).apply {
                maxKeys = 1
                if (config.rootPrefix.isNotBlank()) {
                    prefix = "${config.rootPrefix.trim('/')}/"
                }
            }
            val res = oss.listObjects(req)
            val countHint = res.objectSummaries?.size ?: 0
            Result.success("连接成功！Bucket「${config.bucketName}」可正常读写（示例检测对象: $countHint）")
        } catch (se: ServiceException) {
            Result.failure(Exception(translateServiceException(se)))
        } catch (ce: ClientException) {
            Result.failure(Exception("网络或客户端异常：${ce.message}"))
        } catch (e: Exception) {
            Result.failure(Exception("连接失败：${e.message}"))
        }
    }

    /**
     * Lists all Buckets available under the user's AK/SK (`oss:ListBuckets`) along with their region endpoints.
     */
    suspend fun listAccountBuckets(
        accessKeyId: String,
        accessKeySecret: String,
        serviceEndpoint: String = "https://oss-cn-hangzhou.aliyuncs.com",
    ): Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
        if (accessKeyId.isBlank() || accessKeySecret.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("请先填写 AccessKey ID 和 AccessKey Secret"))
        }
        try {
            val tempCfg = OssConfig(
                endpoint = serviceEndpoint.ifBlank { "https://oss-cn-hangzhou.aliyuncs.com" },
                bucketName = "", // Account-level discovery is outside any bucket.
                accessKeyId = accessKeyId.trim(),
                accessKeySecret = accessKeySecret.trim(),
            )
            val oss = getOrCreateClient(tempCfg)
            val buckets = suspendCancellableCoroutine<List<Pair<String, String>>> { cont ->
                val req = ListBucketsRequest().apply { maxKeys = 200 }
                val task = oss.asyncListBuckets(
                    req,
                    object : OSSCompletedCallback<ListBucketsRequest, ListBucketsResult> {
                        override fun onSuccess(
                            request: ListBucketsRequest?,
                            result: ListBucketsResult?,
                        ) {
                            if (!cont.isActive) return
                            val pairs = result?.buckets.orEmpty().mapNotNull { b ->
                                val name = b.name?.trim().orEmpty()
                                if (name.isEmpty()) null
                                else {
                                    val ep = b.extranetEndpoint?.takeIf { it.isNotBlank() }
                                        ?: b.location?.takeIf { it.isNotBlank() }
                                        ?: "https://oss-cn-hangzhou.aliyuncs.com"
                                    name to ep
                                }
                            }
                            cont.resume(pairs)
                        }

                        override fun onFailure(
                            request: ListBucketsRequest?,
                            clientEx: ClientException?,
                            serviceEx: ServiceException?,
                        ) {
                            if (!cont.isActive) return
                            val msg = if (serviceEx?.errorCode == "AccessDenied") {
                                "该 RAM 子账号未授予列举全部 Bucket 权限（oss:ListBuckets），你可直接手动点击「＋新增 Bucket」输入名称添加"
                            } else {
                                serviceEx?.let { translateServiceException(it) }
                                    ?: clientEx?.message
                                    ?: "获取 Bucket 列表失败"
                            }
                            cont.resumeWithException(Exception(msg))
                        }
                    },
                )
                cont.invokeOnCancellation { task.cancel() }
            }
            Result.success(buckets)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Checks whether the same object key already exists on OSS with matching file size.
     * Prevents re-uploading 100GB even after reinstalling the app.
     */
    suspend fun remoteObjectMatchesSize(
        config: OssConfig,
        objectKey: String,
        expectedSizeBytes: Long,
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        try {
            val oss = getOrCreateClient(config)
            val head = oss.headObject(HeadObjectRequest(config.bucketName, objectKey))
            val remoteLen = head.metadata?.contentLength ?: -1L
            if (remoteLen == expectedSizeBytes && expectedSizeBytes > 0L) {
                Pair(true, head.metadata?.eTag)
            } else {
                Pair(false, null)
            }
        } catch (se: ServiceException) {
            if (se.statusCode == 404 || se.errorCode == "NoSuchKey") {
                Pair(false, null)
            } else {
                throw Exception(translateServiceException(se))
            }
        }
    }

    /**
     * Uploads original media URI from vivo X200s using `MediaStore.setRequireOriginal(uri)`
     * so Motion Photo MP4 streams, Zeiss Ultra HDR gainmaps, and GPS EXIF stay 100% intact.
     */
    suspend fun uploadMediaUri(
        config: OssConfig,
        contentUri: Uri,
        objectKey: String,
        mimeType: String,
        sizeBytes: Long,
        takenAtMillis: Long,
        onProgress: (uploaded: Long, total: Long) -> Unit = { _, _ -> },
    ): String? = withContext(Dispatchers.IO) {
        val oss = getOrCreateClient(config)
        val originalUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                MediaStore.setRequireOriginal(contentUri)
            } catch (_: Throwable) {
                contentUri
            }
        } else {
            contentUri
        }

        val metadata = ObjectMetadata().apply {
            if (mimeType.isNotBlank()) {
                contentType = mimeType
            }
            addUserMetadata("x-oss-meta-taken-at", takenAtMillis.toString())
        }

        if (sizeBytes < 2L * 1024L * 1024L) {
            suspendCancellableCoroutine { cont ->
                val putReq = PutObjectRequest(config.bucketName, objectKey, originalUri).apply {
                    this.metadata = metadata
                    setProgressCallback { _, currentSize, totalSize ->
                        onProgress(currentSize, totalSize)
                    }
                }
                val task = oss.asyncPutObject(
                    putReq,
                    object : OSSCompletedCallback<PutObjectRequest, PutObjectResult> {
                        override fun onSuccess(request: PutObjectRequest?, result: PutObjectResult?) {
                            if (cont.isActive) cont.resume(result?.eTag)
                        }

                        override fun onFailure(
                            request: PutObjectRequest?,
                            clientEx: ClientException?,
                            serviceEx: ServiceException?,
                        ) {
                            if (!cont.isActive) return
                            val msg = serviceEx?.let { translateServiceException(it) }
                                ?: clientEx?.message
                                ?: "上传失败"
                            cont.resumeWithException(Exception(msg))
                        }
                    },
                )
                cont.invokeOnCancellation { task.cancel() }
            }
        } else {
            val checkpointDir = File(appContext.filesDir, "oss_checkpoints").apply { mkdirs() }
            suspendCancellableCoroutine { cont ->
                val resumableReq = ResumableUploadRequest(
                    config.bucketName,
                    objectKey,
                    originalUri,
                    checkpointDir.absolutePath,
                ).apply {
                    this.metadata = metadata
                    partSize = 512L * 1024L // 512 KB parts for steady mobile Wi-Fi resumability
                    setDeleteUploadOnCancelling(false)
                    setProgressCallback { _, currentSize, totalSize ->
                        onProgress(currentSize, totalSize)
                    }
                }
                val task = oss.asyncResumableUpload(
                    resumableReq,
                    object : OSSCompletedCallback<ResumableUploadRequest, ResumableUploadResult> {
                        override fun onSuccess(
                            request: ResumableUploadRequest?,
                            result: ResumableUploadResult?,
                        ) {
                            if (cont.isActive) cont.resume(result?.eTag)
                        }

                        override fun onFailure(
                            request: ResumableUploadRequest?,
                            clientEx: ClientException?,
                            serviceEx: ServiceException?,
                        ) {
                            if (!cont.isActive) return
                            val msg = serviceEx?.let { translateServiceException(it) }
                                ?: clientEx?.message
                                ?: "分片断点上传失败"
                            cont.resumeWithException(Exception(msg))
                        }
                    },
                )
                cont.invokeOnCancellation { task.cancel() }
            }
        }
    }

    data class CloudBucketSnapshot(
        val mediaItems: List<CloudObjectEntity>,
        val discoveredFolders: Set<String>,
    )

    /**
     * Lists all image & video objects plus empty custom folder placeholders from OSS bucket.
     */
    suspend fun listCloudSnapshot(config: OssConfig): CloudBucketSnapshot =
        withContext(Dispatchers.IO) {
            val oss = getOrCreateClient(config)
            val results = ArrayList<CloudObjectEntity>(2048)
            val discoveredFolders = LinkedHashSet<String>()
            val prefixFilter = config.rootPrefix.trim().trim('/').let {
                if (it.isEmpty()) null else "$it/"
            }

            var nextMarker: String? = null
            do {
                val req = ListObjectsRequest(config.bucketName).apply {
                    maxKeys = 1000
                    prefix = prefixFilter
                    marker = nextMarker
                }
                val page = try {
                    oss.listObjects(req)
                } catch (se: ServiceException) {
                    throw Exception(translateServiceException(se))
                }

                for (summary in page.objectSummaries.orEmpty()) {
                    val key = summary.key ?: continue
                    val relativeKey = stripRootPrefix(config.rootPrefix, key)
                    if (relativeKey.startsWith("_app_update/")) continue

                    if (key.endsWith("/") || relativeKey.endsWith("/$FOLDER_KEEP_FILE") || relativeKey == FOLDER_KEEP_FILE) {
                        val rawFolder = when {
                            relativeKey.endsWith("/$FOLDER_KEEP_FILE") -> relativeKey.removeSuffix(FOLDER_KEEP_FILE)
                            key.endsWith("/") -> relativeKey
                            else -> ""
                        }.trim().trim('/')
                        if (rawFolder.isNotEmpty() && !rawFolder.startsWith("_app_update")) {
                            discoveredFolders.add("$rawFolder/")
                        }
                        continue
                    }

                    val ext = key.substringAfterLast('.', "").lowercase()
                    val isImg = ext in IMAGE_EXTENSIONS
                    val isVid = ext in VIDEO_EXTENSIONS
                    if (!isImg && !isVid) continue

                    val fileName = relativeKey.substringAfterLast('/')
                    val folderPath = if (relativeKey.contains('/')) {
                        relativeKey.substringBeforeLast('/') + "/"
                    } else {
                        "根目录/"
                    }
                    discoveredFolders.add(folderPath)
                    val lastModMillis = summary.lastModified?.time ?: System.currentTimeMillis()
                    val takenMillis = parseTakenTimestampFromName(fileName) ?: lastModMillis

                    results.add(
                        CloudObjectEntity(
                            bucketName = config.bucketName,
                            objectKey = key,
                            folderPath = folderPath,
                            fileName = fileName,
                            sizeBytes = summary.size,
                            lastModifiedMillis = lastModMillis,
                            takenAtMillis = takenMillis,
                            isVideo = isVid,
                            eTag = summary.eTag ?: "",
                        )
                    )
                }
                nextMarker = if (page.isTruncated) page.nextMarker else null
            } while (!nextMarker.isNullOrBlank())

            CloudBucketSnapshot(
                mediaItems = results,
                discoveredFolders = discoveredFolders,
            )
        }

    suspend fun listAllCloudMedia(config: OssConfig): List<CloudObjectEntity> =
        listCloudSnapshot(config).mediaItems

    /**
     * Creates a persistent folder placeholder on OSS (`<folder>/.oss_folder_keep`) so empty folders
     * sync across phones and OSS Browser.
     */
    suspend fun createCloudFolder(config: OssConfig, rawFolderName: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleaned = rawFolderName
                .trim()
                .replace('\\', '/')
                .trim('/')
            if (cleaned.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("文件夹名称不能为空"))
            }
            if (cleaned.startsWith("_app_update") || cleaned.contains("..")) {
                return@withContext Result.failure(IllegalArgumentException("不支持该文件夹名称"))
            }
            val normalizedFolder = "$cleaned/"
            val keepKey = buildObjectKey(config.rootPrefix, normalizedFolder, FOLDER_KEEP_FILE)
            try {
                val oss = getOrCreateClient(config)
                val req = PutObjectRequest(config.bucketName, keepKey, ByteArray(0))
                oss.putObject(req)
                Result.success(normalizedFolder)
            } catch (se: ServiceException) {
                Result.failure(Exception(translateServiceException(se)))
            } catch (e: Exception) {
                Result.failure(Exception("新建文件夹失败：${e.message}"))
            }
        }

    /**
     * Server-side zero-traffic OSS object copy within the active bucket.
     */
    suspend fun copyCloudObjectServerSide(
        config: OssConfig,
        sourceObjectKey: String,
        targetObjectKey: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (sourceObjectKey == targetObjectKey) {
            return@withContext Result.success("")
        }
        try {
            val oss = getOrCreateClient(config)
            val copyReq = CopyObjectRequest(
                config.bucketName,
                sourceObjectKey,
                config.bucketName,
                targetObjectKey,
            )
            val res = oss.copyObject(copyReq)
            Result.success(res.eTag ?: "")
        } catch (se: ServiceException) {
            Result.failure(Exception(translateServiceException(se)))
        } catch (e: Exception) {
            Result.failure(Exception("云端复制失败：${e.message}"))
        }
    }

    /**
     * Server-side zero-traffic OSS object move (atomic Copy -> Delete source).
     */
    suspend fun moveCloudObjectServerSide(
        config: OssConfig,
        sourceObjectKey: String,
        targetObjectKey: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (sourceObjectKey == targetObjectKey) {
            return@withContext Result.success("")
        }
        val copyRes = copyCloudObjectServerSide(config, sourceObjectKey, targetObjectKey)
        copyRes.fold(
            onSuccess = { etag ->
                try {
                    val oss = getOrCreateClient(config)
                    oss.deleteObject(DeleteObjectRequest(config.bucketName, sourceObjectKey))
                    Result.success(etag)
                } catch (se: ServiceException) {
                    Result.failure(Exception(translateServiceException(se)))
                } catch (e: Exception) {
                    Result.failure(Exception("已复制但移除原文件失败：${e.message}"))
                }
            },
            onFailure = { err -> Result.failure(err) },
        )
    }

    /**
     * Downloads or copies cached original file into `cacheDir/share_exports/<fileName>` with its real
     * human-readable filename so WeChat / QQ / Wallpaper / System Share displays the proper file name.
     */
    suspend fun prepareShareableFile(
        config: OssConfig,
        objectKey: String,
        fileName: String,
        eTag: String = "",
        expectedSizeBytes: Long = 0L,
    ): File = withContext(Dispatchers.IO) {
        val rawCached = downloadToCacheFile(config, objectKey, eTag, expectedSizeBytes)
        val shareDir = File(appContext.cacheDir, "share_exports").apply { mkdirs() }
        val safeName = fileName.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { rawCached.name }
        val target = File(shareDir, safeName)
        if (!target.exists() || target.length() != rawCached.length()) {
            rawCached.copyTo(target, overwrite = true)
        }
        target
    }

    fun presignThumbnailUrl(
        config: OssConfig,
        objectKey: String,
        isVideo: Boolean,
        sizeBytes: Long = 0L,
    ): String? {
        if (!config.isConfigured) return null
        val processParam = resolveThumbnailProcess(objectKey, isVideo, sizeBytes)
        if (processParam == null) {
            return presignOriginalUrl(config, objectKey)
        }
        return try {
            val oss = getOrCreateClient(config)
            val req = GeneratePresignedUrlRequest(config.bucketName, objectKey).apply {
                method = HttpMethod.GET
                expiration = 3600L
                process = processParam
            }
            oss.presignConstrainedObjectURL(req)
        } catch (_: Exception) {
            presignOriginalUrl(config, objectKey)
        }
    }

    /**
     * Generates a full-aspect-ratio (no-crop `m_lfit`), EXIF-auto-oriented 2048px WebP
     * preview URL to dramatically cut egress traffic while preserving on-demand lossless "原图".
     */
    fun presignPreviewUrl(
        config: OssConfig,
        objectKey: String,
        isVideo: Boolean,
        sizeBytes: Long = 0L,
    ): String? {
        if (!config.isConfigured) return null
        val processParam = resolvePreviewProcess(objectKey, isVideo, sizeBytes)
            ?: return presignOriginalUrl(config, objectKey)
        return try {
            val oss = getOrCreateClient(config)
            val req = GeneratePresignedUrlRequest(config.bucketName, objectKey).apply {
                method = HttpMethod.GET
                expiration = 3600L
                process = processParam
            }
            oss.presignConstrainedObjectURL(req)
        } catch (_: Exception) {
            presignOriginalUrl(config, objectKey)
        }
    }

    /**
     * Generates a lightweight OSS `image/info` URL (~1-3 KB JSON metadata) for EXIF/dimension
     * inspection without downloading multi-megabyte HEIC/DNG originals.
     */
    fun presignImageInfoUrl(
        config: OssConfig,
        objectKey: String,
        sizeBytes: Long = 0L,
    ): String? {
        if (!config.isConfigured) return null
        if (sizeBytes >= OSS_IMAGE_PROCESS_MAX_BYTES) return null
        return try {
            val oss = getOrCreateClient(config)
            val req = GeneratePresignedUrlRequest(config.bucketName, objectKey).apply {
                method = HttpMethod.GET
                expiration = 3600L
                process = "image/info"
            }
            oss.presignConstrainedObjectURL(req)
        } catch (_: Exception) {
            null
        }
    }

    fun presignOriginalUrl(config: OssConfig, objectKey: String): String? {
        if (!config.isConfigured) return null
        return try {
            val oss = getOrCreateClient(config)
            oss.presignConstrainedObjectURL(config.bucketName, objectKey, 3600L)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildOriginalCacheFile(bucketName: String, objectKey: String, eTag: String): File {
        val cacheDir = File(appContext.cacheDir, "cloud_originals").apply { mkdirs() }
        val ext = objectKey.substringAfterLast('.', "jpg")
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^0-9a-z]"""), "")
            .ifBlank { "jpg" }
        val cleanTag = CacheKeyUtils.sanitizeETag(eTag)
        val keySeed = if (cleanTag.isNotEmpty()) "$bucketName|$objectKey|$cleanTag" else "$bucketName|$objectKey"
        return File(cacheDir, "${keySeed.hashCode().toUInt().toString(16)}.$ext")
    }

    /**
     * Returns an already-cached original file from `cacheDir/cloud_originals` if present and valid,
     * refreshing its modification timestamp for LRU retention. Zero network traffic.
     */
    fun getCachedOriginalFile(
        bucketName: String,
        objectKey: String,
        eTag: String = "",
        expectedSizeBytes: Long = 0L,
    ): File? {
        val cacheFile = buildOriginalCacheFile(bucketName, objectKey, eTag)
        if (!cacheFile.exists() || cacheFile.length() <= 0L) return null
        if (expectedSizeBytes > 0L && cacheFile.length() != expectedSizeBytes) return null
        cacheFile.setLastModified(System.currentTimeMillis())
        return cacheFile
    }

    /**
     * Downloads original bytes to app cache (`cloud_originals`) with atomic write and 512 MB LRU eviction.
     */
    suspend fun downloadToCacheFile(
        config: OssConfig,
        objectKey: String,
        eTag: String = "",
        expectedSizeBytes: Long = 0L,
    ): File = withContext(Dispatchers.IO) {
        getCachedOriginalFile(config.bucketName, objectKey, eTag, expectedSizeBytes)?.let {
            return@withContext it
        }
        val cacheFile = buildOriginalCacheFile(config.bucketName, objectKey, eTag)
        val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
        tmpFile.delete()
        try {
            val oss = getOrCreateClient(config)
            val result = oss.getObject(GetObjectRequest(config.bucketName, objectKey))
            result.objectContent.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            cacheFile.delete()
            if (!tmpFile.renameTo(cacheFile)) {
                tmpFile.copyTo(cacheFile, overwrite = true)
                tmpFile.delete()
            }
            cacheFile.setLastModified(System.currentTimeMillis())
            cacheFile.parentFile?.let { evictDirectoryLru(it, CLOUD_ORIGINALS_MAX_BYTES) }
            cacheFile
        } catch (e: Exception) {
            tmpFile.delete()
            throw e
        }
    }

    /**
     * Performs a lightweight HTTP Range GET via the metered OkHttp client.
     */
    suspend fun fetchRangeBytes(
        presignedUrl: String,
        start: Long,
        endInclusive: Long,
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (presignedUrl.isBlank() || start < 0L || endInclusive < start) return@withContext null
        val maxLen = (endInclusive - start + 1L).coerceAtMost(4L * 1024L * 1024L).toInt()
        val request = Request.Builder()
            .url(presignedUrl)
            .header("Range", "bytes=$start-$endInclusive")
            .build()
        try {
            traffic.mediaClient.newCall(request).execute().use { response ->
                if (response.code == 416) return@use byteArrayOf()
                if (response.code != 206 && !(response.code == 200 && start == 0L)) {
                    return@use null
                }
                val input = response.body?.byteStream() ?: return@use null
                val buffer = ByteArray(maxLen)
                var offset = 0
                while (offset < maxLen) {
                    val read = input.read(buffer, offset, maxLen - offset)
                    if (read <= 0) break
                    offset += read
                }
                if (offset == maxLen) buffer else buffer.copyOf(offset)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Streams a specific HTTP byte range directly into [targetFile] via atomic temp file rename.
     */
    suspend fun downloadRangeToFile(
        presignedUrl: String,
        start: Long,
        endInclusive: Long,
        targetFile: File,
    ): Boolean = withContext(Dispatchers.IO) {
        if (presignedUrl.isBlank() || start < 0L || endInclusive < start) return@withContext false
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        tmpFile.delete()
        val request = Request.Builder()
            .url(presignedUrl)
            .header("Range", "bytes=$start-$endInclusive")
            .build()
        try {
            traffic.mediaClient.newCall(request).execute().use { response ->
                if (response.code != 206 && !(response.code == 200 && start == 0L)) {
                    return@use false
                }
                val input = response.body?.byteStream() ?: return@use false
                val expectedLen = endInclusive - start + 1L
                FileOutputStream(tmpFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var remaining = expectedLen
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = input.read(buf, 0, toRead)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        remaining -= read
                    }
                }
                if (tmpFile.length() <= 0L) {
                    tmpFile.delete()
                    return@use false
                }
                targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                true
            }
        } catch (_: IOException) {
            tmpFile.delete()
            false
        } catch (_: Exception) {
            tmpFile.delete()
            false
        }
    }

    /**
     * Downloads original file from OSS and restores it to the exact matching folder & file name
     * in vivo X200s MediaStore (preserving Live Photo / Motion Photo & Zeiss HDR).
     */
    suspend fun downloadToPhoneGallery(
        config: OssConfig,
        item: CloudObjectEntity,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val oss = getOrCreateClient(config)
            val relativeKey = stripRootPrefix(config.rootPrefix, item.objectKey)
            val rawFolder = if (relativeKey.contains('/')) {
                relativeKey.substringBeforeLast('/') + "/"
            } else {
                if (item.isVideo) "${Environment.DIRECTORY_DCIM}/Camera/"
                else "${Environment.DIRECTORY_DCIM}/Camera/"
            }
            // Ensure valid public top-level MediaStore directory per media type on Android 10-15
            // (Videos allow DCIM/Movies/Download; Images allow DCIM/Pictures/Download)
            val allowedTopDirs = if (item.isVideo) {
                listOf(
                    Environment.DIRECTORY_DCIM,
                    Environment.DIRECTORY_MOVIES,
                    Environment.DIRECTORY_DOWNLOADS,
                )
            } else {
                listOf(
                    Environment.DIRECTORY_DCIM,
                    Environment.DIRECTORY_PICTURES,
                    Environment.DIRECTORY_DOWNLOADS,
                )
            }
            val targetRelativePath = when {
                allowedTopDirs.any { rawFolder.startsWith("$it/") || rawFolder == "$it/" } -> rawFolder
                item.isVideo && rawFolder.startsWith("${Environment.DIRECTORY_PICTURES}/") -> {
                    "${Environment.DIRECTORY_MOVIES}/${rawFolder.removePrefix("${Environment.DIRECTORY_PICTURES}/")}"
                }
                !item.isVideo && rawFolder.startsWith("${Environment.DIRECTORY_MOVIES}/") -> {
                    "${Environment.DIRECTORY_PICTURES}/${rawFolder.removePrefix("${Environment.DIRECTORY_MOVIES}/")}"
                }
                item.isVideo -> "${Environment.DIRECTORY_MOVIES}/$rawFolder"
                else -> "${Environment.DIRECTORY_PICTURES}/$rawFolder"
            }

            val mime = guessMimeType(item.fileName, item.isVideo)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = if (item.isVideo) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, targetRelativePath)
                    put(MediaStore.MediaColumns.DATE_TAKEN, item.takenAtMillis)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val resolver = appContext.contentResolver
                val destUri = resolver.insert(collection, values)
                    ?: return@withContext Result.failure(Exception("无法在手机相册创建文件"))

                try {
                    val getRes = oss.getObject(GetObjectRequest(config.bucketName, item.objectKey))
                    getRes.objectContent.use { input ->
                        resolver.openOutputStream(destUri)?.use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        } ?: throw Exception("无法写入相册输出流")
                    }
                    val publishValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(destUri, publishValues, null, null)
                    Result.success("已保存到手机相册：$targetRelativePath${item.fileName}")
                } catch (e: Exception) {
                    resolver.delete(destUri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val targetDir = File(Environment.getExternalStorageDirectory(), targetRelativePath).apply {
                    mkdirs()
                }
                val outFile = File(targetDir, item.fileName)
                val getRes = oss.getObject(GetObjectRequest(config.bucketName, item.objectKey))
                getRes.objectContent.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(outFile.absolutePath),
                    arrayOf(mime),
                    null,
                )
                Result.success("已保存到手机相册：$targetRelativePath${item.fileName}")
            }
        } catch (se: ServiceException) {
            Result.failure(Exception(translateServiceException(se)))
        } catch (e: Exception) {
            Result.failure(Exception("下载失败：${e.message}"))
        }
    }

    suspend fun deleteCloudObject(config: OssConfig, objectKey: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val oss = getOrCreateClient(config)
                oss.deleteObject(DeleteObjectRequest(config.bucketName, objectKey))
                Result.success(Unit)
            } catch (se: ServiceException) {
                if (se.statusCode == 404 || se.errorCode == "NoSuchKey") {
                    Result.success(Unit)
                } else {
                    Result.failure(Exception(translateServiceException(se)))
                }
            } catch (t: Throwable) {
                Result.failure(Exception("删除失败：${t.message ?: t.javaClass.simpleName}"))
            }
        }

    /**
     * Checks `_app_update/version.json` in the user's OSS bucket for a newer APK release.
     */
    suspend fun fetchRemoteAppUpdate(config: OssConfig): Result<RemoteAppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            if (!config.isConfigured) return@withContext Result.success(null)
            try {
                val oss = getOrCreateClient(config)
                val res = oss.getObject(GetObjectRequest(config.bucketName, UPDATE_MANIFEST_KEY))
                val jsonText = res.objectContent.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val obj = JSONObject(jsonText)
                val info = RemoteAppUpdateInfo(
                    versionCode = obj.optInt("versionCode", 0),
                    versionName = obj.optString("versionName", ""),
                    apkObjectKey = obj.optString("apkObjectKey", UPDATE_DEFAULT_APK_KEY),
                    apkSizeBytes = obj.optLong("apkSizeBytes", 0L),
                    releaseNotes = obj.optString("releaseNotes", "体验优化与功能更新"),
                    publishedAt = obj.optString("publishedAt", ""),
                )
                if (info.versionCode <= 0 || info.apkObjectKey.isBlank()) {
                    Result.success(null)
                } else {
                    Result.success(info)
                }
            } catch (se: ServiceException) {
                if (se.statusCode == 404 || se.errorCode == "NoSuchKey") {
                    Result.success(null)
                } else {
                    Result.failure(Exception(translateServiceException(se)))
                }
            } catch (e: Exception) {
                Result.failure(Exception("检查更新失败：${e.message}"))
            }
        }

    /**
     * Checks latest Release on GitHub (`https://api.github.com/repos/xuannnn523/oss-cloud-album/releases/latest`).
     * Whenever a newer tag (e.g. `v1.0.1`, `v1.1.0`, `v2.0.0`) with an `.apk` asset is published on GitHub,
     * the phone automatically pops up the in-app update dialog.
     */
    suspend fun fetchGitHubLatestReleaseUpdate(): Result<RemoteAppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "OSSCloudAlbum-Android")
                }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@withContext Result.success(null)
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(Exception("GitHub 版本检测返回 HTTP $code"))
                }
                val jsonText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val obj = JSONObject(jsonText)
                if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
                    return@withContext Result.success(null)
                }

                val rawTag = obj.optString("tag_name", "").trim()
                val cleanVersion = rawTag.removePrefix("v").removePrefix("V").trim()
                if (cleanVersion.isEmpty()) {
                    return@withContext Result.success(null)
                }

                val assets = obj.optJSONArray("assets")
                var apkUrl: String? = null
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val dlUrl = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                            apkUrl = dlUrl
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }
                if (apkUrl.isNullOrBlank()) {
                    return@withContext Result.success(null)
                }

                val rawPublished = obj.optString("published_at", "")
                    .replace('T', ' ')
                    .removeSuffix("Z")
                    .take(16)
                val bodyNotes = obj.optString("body", "").trim().ifBlank { "发现 GitHub 新版本发布" }

                Result.success(
                    RemoteAppUpdateInfo(
                        versionCode = semverToSyntheticCode(cleanVersion),
                        versionName = cleanVersion,
                        apkObjectKey = "",
                        directDownloadUrl = apkUrl,
                        updateSourceLabel = "GitHub Release",
                        apkSizeBytes = apkSize,
                        releaseNotes = bodyNotes,
                        publishedAt = rawPublished,
                    )
                )
            } catch (e: Exception) {
                Result.failure(Exception("GitHub 检查更新失败：${e.message}"))
            } finally {
                conn?.disconnect()
            }
        }

    /**
     * Downloads the new APK (either from GitHub Release URL with automatic domestic mirror fallback,
     * or from private Aliyun OSS) into `cacheDir/updates/` with real-time progress callbacks.
     */
    suspend fun downloadAppUpdateApk(
        config: OssConfig,
        info: RemoteAppUpdateInfo,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!info.directDownloadUrl.isNullOrBlank()) {
            return@withContext downloadHttpUpdateApkWithFallback(info, onProgress)
        }
        try {
            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val finalFile = File(updatesDir, "oss-cloud-album-v${info.versionCode}.apk")
            if (finalFile.exists() && info.apkSizeBytes > 0L && finalFile.length() == info.apkSizeBytes && isValidApkArchive(finalFile)) {
                onProgress(100)
                return@withContext Result.success(finalFile)
            }
            val tmpFile = File(updatesDir, "oss-cloud-album-v${info.versionCode}.apk.tmp")
            tmpFile.delete()

            val oss = getOrCreateClient(config)
            val getRes = oss.getObject(GetObjectRequest(config.bucketName, info.apkObjectKey))
            val totalLen = getRes.contentLength.takeIf { it > 0L } ?: info.apkSizeBytes

            var downloaded = 0L
            var lastPct = -1
            getRes.objectContent.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (totalLen > 0L) {
                            val pct = ((downloaded * 100L) / totalLen).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            onProgress(100)
            Result.success(finalFile)
        } catch (se: ServiceException) {
            Result.failure(Exception(translateServiceException(se)))
        } catch (e: Exception) {
            Result.failure(Exception("下载更新包失败：${e.message}"))
        }
    }

    private fun downloadHttpUpdateApkWithFallback(
        info: RemoteAppUpdateInfo,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> {
        val rawUrl = info.directDownloadUrl ?: return Result.failure(Exception("缺少安装包下载链接"))
        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val safeVer = info.versionName.replace(Regex("""[^0-9A-Za-z._-]"""), "_")
        val finalFile = File(updatesDir, "oss-cloud-album-gh-$safeVer.apk")
        if (finalFile.exists() &&
            info.apkSizeBytes > 0L &&
            finalFile.length() == info.apkSizeBytes &&
            isValidApkArchive(finalFile)
        ) {
            onProgress(100)
            return Result.success(finalFile)
        }

        val candidateUrls = listOf(
            rawUrl,
            "https://ghfast.top/$rawUrl",
            "https://gh-proxy.com/$rawUrl",
        )

        var lastErr: Exception? = null
        for (candidateUrl in candidateUrls) {
            val tmpFile = File(updatesDir, "oss-cloud-album-gh-$safeVer.apk.tmp")
            tmpFile.delete()
            var conn: HttpURLConnection? = null
            try {
                onProgress(0)
                conn = openFollowingRedirects(candidateUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw Exception("HTTP $code")
                }
                val totalLen = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalLen > 0L) {
                                val pct = ((downloaded * 100L) / totalLen).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (!isValidApkArchive(tmpFile)) {
                    throw Exception("下载文件校验未通过（非有效 APK 包）")
                }
                if (info.apkSizeBytes > 0L && tmpFile.length() != info.apkSizeBytes) {
                    throw Exception("下载文件大小不完整")
                }
                finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                onProgress(100)
                return Result.success(finalFile)
            } catch (e: Exception) {
                lastErr = e
                tmpFile.delete()
            } finally {
                conn?.disconnect()
            }
        }
        return Result.failure(Exception("从 GitHub 下载更新包失败：${lastErr?.message ?: "网络超时"}"))
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "OSSCloudAlbum-Android")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw Exception("重定向缺少目标地址")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw Exception("重定向次数过多")
    }

    private fun isValidApkArchive(file: File): Boolean {
        if (!file.exists() || file.length() < 64 * 1024L) return false
        return try {
            val magic = ByteArray(4)
            FileInputStream(file).use { fis ->
                if (fis.read(magic) != 4) return false
            }
            magic[0] == 0x50.toByte() &&
                magic[1] == 0x4B.toByte() &&
                magic[2] == 0x03.toByte() &&
                magic[3] == 0x04.toByte()
        } catch (_: Exception) {
            false
        }
    }

    private fun translateServiceException(se: ServiceException): String {
        return when (se.errorCode) {
            "InvalidAccessKeyId" -> "AccessKey ID 不存在或已禁用，请检查 RAM 子账号密钥"
            "SignatureDoesNotMatch" -> "AccessKey Secret 签名不匹配，请检查密钥是否复制了多余空格"
            "NoSuchBucket" -> "Bucket「不存在」或所选地域（Endpoint）与 Bucket 所在地域不一致"
            "AccessDenied" -> "权限不足（AccessDenied）：请给该 RAM 子账号授予此 Bucket 的读写权限"
            else -> "阿里云 OSS 错误（${se.errorCode} / HTTP ${se.statusCode}）：${se.rawMessage ?: se.message}"
        }
    }

    companion object {
        const val UPDATE_MANIFEST_KEY = "_app_update/version.json"
        const val UPDATE_DEFAULT_APK_KEY = "_app_update/oss-cloud-album-latest.apk"
        const val GITHUB_LATEST_RELEASE_API =
            "https://api.github.com/repos/xuannnn523/oss-cloud-album/releases/latest"
        const val FOLDER_KEEP_FILE = ".oss_folder_keep"
        const val FAVORITES_FOLDER = "收藏/"
        const val OSS_IMAGE_PROCESS_MAX_BYTES = 19L * 1024L * 1024L
        const val CLOUD_ORIGINALS_MAX_BYTES = 512L * 1024L * 1024L // 512 MB LRU cap

        const val THUMBNAIL_IMAGE_PROCESS = "image/resize,m_lfit,w_320,q_75/auto-orient,1/format,webp"
        const val THUMBNAIL_VIDEO_PROCESS = "video/snapshot,t_1000,f_jpg,w_320,m_fast"
        const val PREVIEW_IMAGE_PROCESS = "image/resize,m_lfit,l_2048,q_85/auto-orient,1/format,webp"

        fun resolveThumbnailProcess(
            objectKey: String,
            isVideo: Boolean,
            sizeBytes: Long = 0L,
        ): String? {
            if (!isVideo && sizeBytes >= OSS_IMAGE_PROCESS_MAX_BYTES) return null
            if (isVideo) return THUMBNAIL_VIDEO_PROCESS
            val ext = objectKey.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext == "gif" || ext == "dng") return null
            return THUMBNAIL_IMAGE_PROCESS
        }

        fun resolvePreviewProcess(
            objectKey: String,
            isVideo: Boolean,
            sizeBytes: Long = 0L,
        ): String? {
            if (isVideo || sizeBytes >= OSS_IMAGE_PROCESS_MAX_BYTES) return null
            val ext = objectKey.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext == "gif" || ext == "dng") return null
            return PREVIEW_IMAGE_PROCESS
        }

        /**
         * Evicts oldest-modified files in [dir] until total size is within [maxBytes].
         * Returns the number of bytes freed.
         */
        fun evictDirectoryLru(dir: File, maxBytes: Long = CLOUD_ORIGINALS_MAX_BYTES): Long {
            if (!dir.exists() || !dir.isDirectory || maxBytes <= 0L) return 0L
            val files = dir.listFiles()?.filter { it.isFile } ?: return 0L
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= maxBytes) return 0L

            val targetBytes = (maxBytes * 85L) / 100L
            var freed = 0L
            for (file in files.sortedBy { it.lastModified() }) {
                if (totalBytes <= targetBytes) break
                val len = file.length()
                if (file.delete()) {
                    totalBytes -= len
                    freed += len
                }
            }
            return freed
        }

        fun compareSemanticVersions(v1: String, v2: String): Int {
            val p1 = parseVersionParts(v1)
            val p2 = parseVersionParts(v2)
            val maxLen = maxOf(p1.size, p2.size)
            for (i in 0 until maxLen) {
                val a = p1.getOrElse(i) { 0 }
                val b = p2.getOrElse(i) { 0 }
                if (a != b) return a.compareTo(b)
            }
            return 0
        }

        private fun parseVersionParts(raw: String): List<Int> {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            return cleaned.split('.').map { it.trim().toIntOrNull() ?: 0 }
        }

        fun semverToSyntheticCode(versionName: String): Int {
            val parts = parseVersionParts(versionName)
            val major = parts.getOrElse(0) { 1 }
            val minor = parts.getOrElse(1) { 0 }
            val patch = parts.getOrElse(2) { 0 }
            return major * 100 + minor * 10 + patch
        }

        val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng", "avif"
        )
        val VIDEO_EXTENSIONS = setOf(
            "mp4", "mov", "mkv", "3gp", "webm", "avi", "m4v"
        )

        // Matches:
        // 1) IMG_20261221_193015, video_20261016_175849, PXL_20261221_193015123
        // 2) Screenshot_2026-12-21-19-30-15, 2026_12_21_19_30_15, 2026-12-21 19.30.15
        // 3) IMG20261221193015, VID20261016175849 (14 contiguous digits without separator)
        // 4) IMG-20261221-WA0001 (date-only camera/chat files)
        // 5) mmexport1734780000123, wx_camera_1734780000123 (bounded 13-digit epoch ms or 10-digit epoch s)
        private val COMPACT_DATE_REGEX =
            Regex("""(19\d{2}|20\d{2})(0[1-9]|1[0-2])([0-2]\d|3[01])[_-](\d{2})(\d{2})(\d{2})""")
        private val SEPARATED_DATE_REGEX =
            Regex("""(19\d{2}|20\d{2})[-_.](0[1-9]|1[0-2])[-_.]([0-2]\d|3[01])[-_. T](\d{2})[-_.:](\d{2})[-_.:](\d{2})""")
        private val CONTIGUOUS_14_DATE_REGEX =
            Regex("""(?<!\d)(19\d{2}|20\d{2})(0[1-9]|1[0-2])([0-2]\d|3[01])([01]\d|2[0-3])([0-5]\d)([0-5]\d)(?!\d)""")
        private val DATE_ONLY_REGEX =
            Regex("""(?:^|[A-Za-z_-])(19\d{2}|20\d{2})[-_]?(0[1-9]|1[0-2])[-_]?([0-2]\d|3[01])(?:[-_.]|$)""")
        private val EPOCH_MS_REGEX = Regex("""(?<!\d)(1[0-9]\d{11})(?!\d)""")
        private val EPOCH_SEC_REGEX =
            Regex("""(?:mmexport|wx_camera|export|timestamp|video|img|vid)[_-]?(1[2-9]\d{8})(?!\d)""", RegexOption.IGNORE_CASE)

        private const val MIN_REASONABLE_EPOCH_MS = 631_152_000_000L // 1990-01-01

        fun sanitizeTimestampMillis(candidateMillis: Long, fallbackMillis: Long): Long {
            val maxAllowed = System.currentTimeMillis() + 86_400_000L
            return if (candidateMillis in MIN_REASONABLE_EPOCH_MS..maxAllowed) {
                candidateMillis
            } else {
                fallbackMillis.coerceAtMost(maxAllowed)
            }
        }

        fun parseTakenTimestampFromName(fileName: String): Long? {
            val maxAllowed = System.currentTimeMillis() + 86_400_000L
            val stem = fileName.substringBeforeLast('.', fileName)

            val mDateTime = COMPACT_DATE_REGEX.find(stem)
                ?: SEPARATED_DATE_REGEX.find(stem)
                ?: CONTIGUOUS_14_DATE_REGEX.find(stem)
            if (mDateTime != null) {
                val parsed = try {
                    val dt = LocalDateTime.of(
                        mDateTime.groupValues[1].toInt(),
                        mDateTime.groupValues[2].toInt(),
                        mDateTime.groupValues[3].toInt(),
                        mDateTime.groupValues[4].toInt().coerceIn(0, 23),
                        mDateTime.groupValues[5].toInt().coerceIn(0, 59),
                        mDateTime.groupValues[6].toInt().coerceIn(0, 59),
                    )
                    dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } catch (_: Exception) {
                    null
                }
                if (parsed != null && parsed in MIN_REASONABLE_EPOCH_MS..maxAllowed) {
                    return parsed
                }
            }

            val mEpochMs = EPOCH_MS_REGEX.find(stem)
            if (mEpochMs != null) {
                val ms = mEpochMs.groupValues[1].toLongOrNull()
                if (ms != null && ms in 946_684_800_000L..maxAllowed) {
                    return ms
                }
            }

            val mEpochSec = EPOCH_SEC_REGEX.find(stem)
            if (mEpochSec != null) {
                val sec = mEpochSec.groupValues[1].toLongOrNull()
                val ms = sec?.times(1000L)
                if (ms != null && ms in 1_199_145_600_000L..maxAllowed) {
                    return ms
                }
            }

            val mDateOnly = DATE_ONLY_REGEX.find(stem)
            if (mDateOnly != null) {
                val parsed = try {
                    val dt = LocalDateTime.of(
                        mDateOnly.groupValues[1].toInt(),
                        mDateOnly.groupValues[2].toInt(),
                        mDateOnly.groupValues[3].toInt(),
                        12,
                        0,
                        0,
                    )
                    dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } catch (_: Exception) {
                    null
                }
                if (parsed != null && parsed in MIN_REASONABLE_EPOCH_MS..maxAllowed) {
                    return parsed
                }
            }

            return null
        }

        private fun guessMimeType(fileName: String, isVideo: Boolean): String {
            return when (fileName.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "gif" -> "image/gif"
                "dng" -> "image/x-adobe-dng"
                "mp4" -> "video/mp4"
                "mov" -> "video/quicktime"
                "mkv" -> "video/x-matroska"
                else -> if (isVideo) "video/mp4" else "image/jpeg"
            }
        }
    }
}
