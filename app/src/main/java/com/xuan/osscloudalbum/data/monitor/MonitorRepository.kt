package com.xuan.osscloudalbum.data.monitor

import com.xuan.osscloudalbum.data.prefs.MonitorSettings
import com.xuan.osscloudalbum.data.prefs.OssConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal data class Reading<T>(
    val value: T? = null,
    val error: String? = null,
    val timestamp: Long = 0,
    val loading: Boolean = false,
)

internal class CachedQuery<T>(minutes: Int) {
    private val ttl = minutes * 60_000L
    private val mutex = Mutex()
    private val state = MutableStateFlow(Reading<T>())
    val reading = state.asStateFlow()

    suspend fun refresh(now: Long, fetch: (T?) -> T) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = state.value
            if (old.timestamp != 0L && now - old.timestamp in 0 until ttl) return@withLock
            state.value = old.copy(loading = true)
            try {
                state.value = Reading(value = fetch(old.value), timestamp = now)
            } catch (e: CancellationException) {
                state.value = old
                throw e
            } catch (e: Exception) {
                val hint = (e as? MonitorFailure)?.hint ?: "网络或响应异常，请稍后刷新"
                state.value = Reading(error = hint, timestamp = now)
            }
        }
    }
}

internal class AccountQueries(val api: CloudUsage) {
    val daily = CachedQuery<Bill>(30)
    val monthly = CachedQuery<Bill>(30)
    val payments = CachedQuery<Payments>(30)
    val balance = CachedQuery<Balance>(30)
    private val buckets = mutableMapOf<String, CachedQuery<MetricHistory>>()
    fun metrics(bucket: String) = buckets.getOrPut(bucket) { CachedQuery(5) }
}

// Keep financial data in memory only. Never reuse it across accounts or Beijing dates.
internal class MonitorRepository {
    private var id = ""
    private var secret = ""
    private var day: LocalDate? = null
    private var cached: AccountQueries? = null

    fun queries(config: OssConfig, monitor: MonitorSettings, date: LocalDate): AccountQueries {
        val keyId = monitor.id.ifBlank { config.accessKeyId }
        val keySecret = monitor.secret.ifBlank { config.accessKeySecret }
        if (keyId != id || keySecret != secret || day != date) {
            id = keyId
            secret = keySecret
            day = date
            cached = AccountQueries(CloudUsage(AliyunRpc(keyId, keySecret)))
        }
        return checkNotNull(cached)
    }
}
