package com.xuan.osscloudalbum.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BucketProfile(
    val id: String,
    val alias: String,
    val bucketName: String,
    val endpoint: String,
    val rootPrefix: String = "",
    val selectedAutoFolders: Set<String> = emptySet(),
) {
    val displayTitle: String
        get() = if (alias.isNotBlank() && alias != bucketName) {
            "$alias ($bucketName)"
        } else {
            bucketName
        }

    val shortTitle: String
        get() = alias.ifBlank { bucketName }
}

data class OssConfig(
    val endpoint: String = "https://oss-cn-hangzhou.aliyuncs.com",
    val bucketName: String = "",
    val bucketAlias: String = "",
    val activeProfileId: String = "",
    val profiles: List<BucketProfile> = emptyList(),
    val accessKeyId: String = "",
    val accessKeySecret: String = "",
    val rootPrefix: String = "",
    val autoBackupEnabled: Boolean = false,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val syncIntervalHours: Int = 6,
    val selectedAutoFolders: Set<String> = emptySet(),
) {
    val isConfigured: Boolean
        get() = endpoint.isNotBlank() &&
            bucketName.isNotBlank() &&
            accessKeyId.isNotBlank() &&
            accessKeySecret.isNotBlank()

    val hasCredentials: Boolean
        get() = accessKeyId.isNotBlank() && accessKeySecret.isNotBlank()

    fun configForProfile(profileId: String?): OssConfig {
        if (profileId.isNullOrBlank()) return this
        val target = profiles.firstOrNull { it.id == profileId } ?: return this
        return copy(
            activeProfileId = target.id,
            bucketName = target.bucketName,
            bucketAlias = target.alias,
            endpoint = target.endpoint,
            rootPrefix = target.rootPrefix,
            selectedAutoFolders = target.selectedAutoFolders,
        )
    }
}

data class AliyunRegionPreset(
    val label: String,
    val endpoint: String,
)

object AliyunRegions {
    val presets = listOf(
        AliyunRegionPreset("华东1（杭州）", "https://oss-cn-hangzhou.aliyuncs.com"),
        AliyunRegionPreset("华东2（上海）", "https://oss-cn-shanghai.aliyuncs.com"),
        AliyunRegionPreset("华北2（北京）", "https://oss-cn-beijing.aliyuncs.com"),
        AliyunRegionPreset("华北1（青岛）", "https://oss-cn-qingdao.aliyuncs.com"),
        AliyunRegionPreset("华北3（张家口）", "https://oss-cn-zhangjiakou.aliyuncs.com"),
        AliyunRegionPreset("华南1（深圳）", "https://oss-cn-shenzhen.aliyuncs.com"),
        AliyunRegionPreset("华南3（广州）", "https://oss-cn-guangzhou.aliyuncs.com"),
        AliyunRegionPreset("西南1（成都）", "https://oss-cn-chengdu.aliyuncs.com"),
        AliyunRegionPreset("中国香港", "https://oss-cn-hongkong.aliyuncs.com"),
    )

    fun normalizeLocationToEndpoint(locationOrEndpoint: String?): String {
        val raw = locationOrEndpoint?.trim().orEmpty()
        if (raw.isEmpty()) return "https://oss-cn-hangzhou.aliyuncs.com"
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            return raw.trimEnd('/')
        }
        return if (raw.endsWith(".aliyuncs.com")) {
            "https://${raw.trimEnd('/')}"
        } else {
            "https://$raw.aliyuncs.com"
        }
    }
}

internal class MonitorSettings(
    val id: String,
    val secret: String,
    val limitGb: Double,
    val minimumBalance: Double,
)

class OssSettingsStore(context: Context) {

    private val securePrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "oss_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val appPrefs: SharedPreferences =
        context.getSharedPreferences("oss_app_prefs", Context.MODE_PRIVATE)

    private val _monitor by lazy {
        MutableStateFlow(MonitorSettings(
            securePrefs.getString("monitor_id", null).orEmpty(),
            securePrefs.getString("monitor_secret", null).orEmpty(),
            appPrefs.getString("traffic_limit", null)?.toDoubleOrNull() ?: 0.0,
            appPrefs.getString("balance_limit", null)?.toDoubleOrNull() ?: 0.0,
        ))
    }
    internal val monitor: StateFlow<MonitorSettings> get() = _monitor

    internal fun saveMonitor(value: MonitorSettings) {
        require(value.id.isBlank() == value.secret.isBlank())
        securePrefs.edit().putString("monitor_id", value.id)
            .putString("monitor_secret", value.secret).apply()
        appPrefs.edit().putString("traffic_limit", value.limitGb.toString())
            .putString("balance_limit", value.minimumBalance.toString()).apply()
        _monitor.value = value
    }

    private val _config: MutableStateFlow<OssConfig>

    init {
        migrateLegacySingleBucketIfNeeded()
        _config = MutableStateFlow(loadConfig())
    }

    val config: StateFlow<OssConfig> = _config.asStateFlow()

    /**
     * Seamlessly migrates v1.0.0 / v1.1.0 single-bucket config into v1.2.0 multi-bucket profiles
     * without losing any user settings or selected auto-backup folders.
     */
    private fun migrateLegacySingleBucketIfNeeded() {
        val existingJson = appPrefs.getString(KEY_PROFILES_JSON, null)
        if (!existingJson.isNullOrBlank()) return

        val legacyBucket = appPrefs.getString(KEY_BUCKET, "")?.trim().orEmpty()
        if (legacyBucket.isEmpty()) return

        val legacyEndpoint = normalizeEndpoint(
            appPrefs.getString(KEY_ENDPOINT, "https://oss-cn-hangzhou.aliyuncs.com")
                ?: "https://oss-cn-hangzhou.aliyuncs.com"
        )
        val legacyPrefix = appPrefs.getString(KEY_ROOT_PREFIX, "")?.trim()?.trim('/').orEmpty()
        val legacyFolders = appPrefs.getStringSet(KEY_AUTO_FOLDERS, emptySet())?.toSet() ?: emptySet()

        val initialProfile = BucketProfile(
            id = UUID.randomUUID().toString(),
            alias = legacyBucket,
            bucketName = legacyBucket,
            endpoint = legacyEndpoint,
            rootPrefix = legacyPrefix,
            selectedAutoFolders = legacyFolders,
        )
        persistProfiles(listOf(initialProfile), initialProfile.id)
    }

    private fun loadConfig(): OssConfig {
        val profiles = readProfilesFromPrefs()
        val savedActiveId = appPrefs.getString(KEY_ACTIVE_PROFILE_ID, "") ?: ""
        val active = profiles.firstOrNull { it.id == savedActiveId } ?: profiles.firstOrNull()

        val fallbackEndpoint = appPrefs.getString(KEY_ENDPOINT, "https://oss-cn-hangzhou.aliyuncs.com")
            ?: "https://oss-cn-hangzhou.aliyuncs.com"
        val fallbackBucket = appPrefs.getString(KEY_BUCKET, "") ?: ""
        val fallbackPrefix = appPrefs.getString(KEY_ROOT_PREFIX, "") ?: ""
        val fallbackFolders = appPrefs.getStringSet(KEY_AUTO_FOLDERS, emptySet())?.toSet() ?: emptySet()

        return OssConfig(
            endpoint = active?.endpoint ?: fallbackEndpoint,
            bucketName = active?.bucketName ?: fallbackBucket,
            bucketAlias = active?.alias ?: fallbackBucket,
            activeProfileId = active?.id ?: "",
            profiles = profiles,
            accessKeyId = securePrefs.getString(KEY_AK, "") ?: "",
            accessKeySecret = securePrefs.getString(KEY_SK, "") ?: "",
            rootPrefix = active?.rootPrefix ?: fallbackPrefix,
            autoBackupEnabled = appPrefs.getBoolean(KEY_AUTO_BACKUP, false),
            wifiOnly = appPrefs.getBoolean(KEY_WIFI_ONLY, true),
            chargingOnly = appPrefs.getBoolean(KEY_CHARGING_ONLY, false),
            syncIntervalHours = appPrefs.getInt(KEY_SYNC_INTERVAL, 6),
            selectedAutoFolders = active?.selectedAutoFolders ?: fallbackFolders,
        )
    }

    private fun readProfilesFromPrefs(): List<BucketProfile> {
        val raw = appPrefs.getString(KEY_PROFILES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val bucket = obj.optString("bucketName").trim()
                    if (bucket.isEmpty()) continue
                    val foldersArr = obj.optJSONArray("selectedAutoFolders")
                    val folders = mutableSetOf<String>()
                    if (foldersArr != null) {
                        for (j in 0 until foldersArr.length()) {
                            val f = foldersArr.optString(j)
                            if (f.isNotBlank()) folders.add(f)
                        }
                    }
                    add(
                        BucketProfile(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            alias = obj.optString("alias").ifBlank { bucket },
                            bucketName = bucket,
                            endpoint = normalizeEndpoint(
                                obj.optString("endpoint", "https://oss-cn-hangzhou.aliyuncs.com")
                            ),
                            rootPrefix = obj.optString("rootPrefix").trim().trim('/'),
                            selectedAutoFolders = folders,
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistProfiles(profiles: List<BucketProfile>, activeId: String) {
        val arr = JSONArray()
        for (p in profiles) {
            val foldersJson = JSONArray()
            p.selectedAutoFolders.forEach { foldersJson.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("alias", p.alias)
                    put("bucketName", p.bucketName)
                    put("endpoint", p.endpoint)
                    put("rootPrefix", p.rootPrefix)
                    put("selectedAutoFolders", foldersJson)
                }
            )
        }
        val active = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
        appPrefs.edit().apply {
            putString(KEY_PROFILES_JSON, arr.toString())
            putString(KEY_ACTIVE_PROFILE_ID, active?.id ?: "")
            // Keep legacy keys mirrored to active profile for backward compatibility
            putString(KEY_BUCKET, active?.bucketName ?: "")
            putString(KEY_ENDPOINT, active?.endpoint ?: "https://oss-cn-hangzhou.aliyuncs.com")
            putString(KEY_ROOT_PREFIX, active?.rootPrefix ?: "")
            putStringSet(KEY_AUTO_FOLDERS, active?.selectedAutoFolders ?: emptySet())
        }.apply()
    }

    fun updateAccessKeys(accessKeyId: String, accessKeySecret: String) {
        securePrefs.edit()
            .putString(KEY_AK, accessKeyId.trim())
            .putString(KEY_SK, accessKeySecret.trim())
            .apply()
        _config.value = loadConfig()
    }

    /**
     * Saves AK/SK AND upserts the active (or new) Bucket profile.
     */
    fun saveCredentialsAndActiveBucket(
        profileId: String?,
        alias: String,
        endpoint: String,
        bucketName: String,
        accessKeyId: String,
        accessKeySecret: String,
        rootPrefix: String,
    ): BucketProfile {
        securePrefs.edit()
            .putString(KEY_AK, accessKeyId.trim())
            .putString(KEY_SK, accessKeySecret.trim())
            .apply()

        return upsertBucketProfile(
            profileId = profileId,
            alias = alias,
            bucketName = bucketName,
            endpoint = endpoint,
            rootPrefix = rootPrefix,
            makeActive = true,
        )
    }

    fun upsertBucketProfile(
        profileId: String? = null,
        alias: String,
        bucketName: String,
        endpoint: String,
        rootPrefix: String = "",
        makeActive: Boolean = true,
    ): BucketProfile {
        val cleanBucket = bucketName.trim()
        val cleanEndpoint = normalizeEndpoint(endpoint)
        val cleanPrefix = rootPrefix.trim().trim('/')
        val cleanAlias = alias.trim().ifBlank { cleanBucket }

        val currentList = readProfilesFromPrefs().toMutableList()
        val existingIdx = currentList.indexOfFirst {
            (profileId != null && it.id == profileId) ||
                (profileId == null && it.bucketName == cleanBucket && it.rootPrefix == cleanPrefix)
        }

        val savedProfile = if (existingIdx >= 0) {
            val old = currentList[existingIdx]
            old.copy(
                alias = cleanAlias,
                bucketName = cleanBucket,
                endpoint = cleanEndpoint,
                rootPrefix = cleanPrefix,
            ).also { currentList[existingIdx] = it }
        } else {
            val defaultFolders = if (currentList.isEmpty()) setOf("DCIM/Camera/") else emptySet()
            BucketProfile(
                id = UUID.randomUUID().toString(),
                alias = cleanAlias,
                bucketName = cleanBucket,
                endpoint = cleanEndpoint,
                rootPrefix = cleanPrefix,
                selectedAutoFolders = defaultFolders,
            ).also { currentList.add(it) }
        }

        val nextActiveId = if (makeActive || _config.value.activeProfileId.isBlank()) {
            savedProfile.id
        } else {
            _config.value.activeProfileId
        }

        persistProfiles(currentList, nextActiveId)
        _config.value = loadConfig()
        return savedProfile
    }

    fun switchActiveBucket(profileId: String) {
        val currentList = readProfilesFromPrefs()
        if (currentList.none { it.id == profileId }) return
        persistProfiles(currentList, profileId)
        _config.value = loadConfig()
    }

    fun deleteBucketProfile(profileId: String) {
        val currentList = readProfilesFromPrefs().filterNot { it.id == profileId }
        val nextActiveId = if (_config.value.activeProfileId == profileId) {
            currentList.firstOrNull()?.id ?: ""
        } else {
            _config.value.activeProfileId
        }
        persistProfiles(currentList, nextActiveId)
        _config.value = loadConfig()
    }

    fun importBuckets(buckets: List<Pair<String, String>>): Int {
        val currentList = readProfilesFromPrefs().toMutableList()
        var added = 0
        for ((name, rawEndpoint) in buckets) {
            val cleanName = name.trim()
            if (cleanName.isEmpty()) continue
            if (currentList.any { it.bucketName == cleanName }) continue
            currentList.add(
                BucketProfile(
                    id = UUID.randomUUID().toString(),
                    alias = cleanName,
                    bucketName = cleanName,
                    endpoint = AliyunRegions.normalizeLocationToEndpoint(rawEndpoint),
                    rootPrefix = "",
                    selectedAutoFolders = emptySet(),
                )
            )
            added++
        }
        val activeId = _config.value.activeProfileId.ifBlank {
            currentList.firstOrNull()?.id ?: ""
        }
        persistProfiles(currentList, activeId)
        _config.value = loadConfig()
        return added
    }

    fun updateSyncPolicy(
        autoBackupEnabled: Boolean? = null,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        syncIntervalHours: Int? = null,
    ) {
        appPrefs.edit().apply {
            autoBackupEnabled?.let { putBoolean(KEY_AUTO_BACKUP, it) }
            wifiOnly?.let { putBoolean(KEY_WIFI_ONLY, it) }
            chargingOnly?.let { putBoolean(KEY_CHARGING_ONLY, it) }
            syncIntervalHours?.let { putInt(KEY_SYNC_INTERVAL, it) }
        }.apply()
        _config.value = loadConfig()
    }

    fun setFolderAutoBackup(relativePath: String, enabled: Boolean) {
        val currentList = readProfilesFromPrefs().toMutableList()
        val activeId = _config.value.activeProfileId
        val idx = currentList.indexOfFirst { it.id == activeId }
        if (idx >= 0) {
            val updatedFolders = currentList[idx].selectedAutoFolders.toMutableSet()
            if (enabled) updatedFolders.add(relativePath) else updatedFolders.remove(relativePath)
            currentList[idx] = currentList[idx].copy(selectedAutoFolders = updatedFolders)
            persistProfiles(currentList, activeId)
        } else {
            val fallback = _config.value.selectedAutoFolders.toMutableSet()
            if (enabled) fallback.add(relativePath) else fallback.remove(relativePath)
            appPrefs.edit().putStringSet(KEY_AUTO_FOLDERS, fallback).apply()
        }
        _config.value = loadConfig()
    }

    fun setAllAutoFolders(folders: Set<String>) {
        val currentList = readProfilesFromPrefs().toMutableList()
        val activeId = _config.value.activeProfileId
        val idx = currentList.indexOfFirst { it.id == activeId }
        if (idx >= 0) {
            currentList[idx] = currentList[idx].copy(selectedAutoFolders = folders)
            persistProfiles(currentList, activeId)
        } else {
            appPrefs.edit().putStringSet(KEY_AUTO_FOLDERS, folders).apply()
        }
        _config.value = loadConfig()
    }

    fun getCustomCloudFolders(bucketName: String): Set<String> {
        if (bucketName.isBlank()) return emptySet()
        return appPrefs.getStringSet("$KEY_CUSTOM_CLOUD_FOLDERS_PREFIX$bucketName", emptySet())
            ?.toSet()
            ?: emptySet()
    }

    fun addCustomCloudFolders(bucketName: String, folderPaths: Collection<String>) {
        if (bucketName.isBlank() || folderPaths.isEmpty()) return
        val key = "$KEY_CUSTOM_CLOUD_FOLDERS_PREFIX$bucketName"
        val updated = getCustomCloudFolders(bucketName).toMutableSet()
        folderPaths.forEach { raw ->
            val clean = raw.trim().trim('/')
            if (clean.isNotEmpty() && !clean.startsWith("_app_update")) {
                updated.add("$clean/")
            }
        }
        appPrefs.edit().putStringSet(key, updated).apply()
    }

    private fun normalizeEndpoint(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return "https://oss-cn-hangzhou.aliyuncs.com"
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    companion object {
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_BUCKET = "bucket_name"
        private const val KEY_ROOT_PREFIX = "root_prefix"
        private const val KEY_PROFILES_JSON = "bucket_profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_bucket_profile_id"
        private const val KEY_AK = "access_key_id"
        private const val KEY_SK = "access_key_secret"
        private const val KEY_AUTO_BACKUP = "auto_backup_enabled"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val KEY_SYNC_INTERVAL = "sync_interval_hours"
        private const val KEY_AUTO_FOLDERS = "selected_auto_folders"
        private const val KEY_CUSTOM_CLOUD_FOLDERS_PREFIX = "custom_cloud_folders_"
    }
}
