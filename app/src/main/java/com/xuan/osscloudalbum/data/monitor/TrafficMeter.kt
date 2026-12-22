package com.xuan.osscloudalbum.data.monitor

import android.content.Context
import com.xuan.osscloudalbum.data.prefs.OssSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.ForwardingSource
import okio.buffer

internal fun externalHost(host: String): Boolean =
    !host.contains("-internal.") && !host.contains(".internal.") &&
        !host.contains(".vpc.") && !host.contains("-vpc.")

internal class TrafficMeter(context: Context, private val settings: OssSettingsStore) {
    private val prefs = context.getSharedPreferences("oss_traffic", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dirty = mutableSetOf<String>()
    val alerts = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val usage = MutableStateFlow(prefs.all.mapNotNull { (bucket, raw) ->
        runCatching { bucket to Usage.decode(raw as String) }.getOrNull()
    }.toMap())

    val mediaClient = OkHttpClient.Builder()
        .addNetworkInterceptor(MeterInterceptor(::mediaBucket, ::record))
        .build()

    private fun mediaBucket(host: String): String? {
        val config = settings.config.value
        val bucket = host.substringBefore('.')
        if (host.endsWith(".aliyuncs.com") && host.substringAfter('.').startsWith("oss-")) {
            return bucket
        }
        return config.profiles.firstOrNull {
            val endpoint = it.endpoint.toHttpUrlOrNull()?.host
            host == endpoint || host == "${it.bucketName}.$endpoint"
        }?.bucketName
    }

    @Synchronized
    fun record(bucket: String, bytes: Long, upload: Boolean) {
        if (bytes <= 0 || bucket.isBlank()) return
        val now = System.currentTimeMillis()
        val date = now.beijingTime().toLocalDate()
        val previousTotal = aggregateUsage(usage.value, date).month.download
        val previous = usage.value[bucket]?.asOf(date) ?: Usage(date)
        val next = previous.add(now, bytes, upload)
        val updated = usage.value + (bucket to next)
        usage.value = updated
        val limit = settings.monitor.value.limitGb * GB
        if (limit > 0 && previousTotal < limit && aggregateUsage(updated, date).month.download >= limit) {
            alerts.tryEmit("本月全账号公网下载已达到设定阈值")
        }
        // Coalesce high-frequency socket reads without doing disk I/O on the transport thread.
        if (dirty.add(bucket)) scope.launch {
            delay(500)
            synchronized(this@TrafficMeter) {
                dirty.remove(bucket)
                prefs.edit().putString(bucket, usage.value.getValue(bucket).encode()).apply()
            }
        }
    }
}

// A network interceptor runs once per HTTP exchange, including retries, never on cache hits.
internal class MeterInterceptor(
    private val bucketFor: (String) -> String?,
    private val record: (String, Long, Boolean) -> Unit,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        val bucket = if (externalHost(host)) runCatching { bucketFor(host) }.getOrNull() else null
        if (bucket == null) return chain.proceed(request)
        fun count(n: Long, upload: Boolean) {
            if (n > 0) runCatching { record(bucket, n, upload) }
        }

        val body = request.body
        val measured = if (body == null) request else request.newBuilder().method(
            request.method,
            object : RequestBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun isOneShot() = body.isOneShot()
                override fun writeTo(sink: BufferedSink) {
                    val output = object : ForwardingSink(sink) {
                        override fun write(source: Buffer, byteCount: Long) {
                            super.write(source, byteCount)
                            count(byteCount, true)
                        }
                    }.buffer()
                    body.writeTo(output)
                    output.emit()
                }
            },
        ).build()
        val response = chain.proceed(measured)
        val incoming = response.body ?: return response
        if (!response.isSuccessful) return response
        return response.newBuilder().body(object : ResponseBody() {
            private val input = object : ForwardingSource(incoming.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long =
                    super.read(sink, byteCount).also { count(it, false) }
            }.buffer()
            override fun source() = input
            override fun contentLength() = incoming.contentLength()
            override fun contentType() = incoming.contentType()
        }).build()
    }
}
