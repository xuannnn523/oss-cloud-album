package com.xuan.osscloudalbum.data.monitor

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal enum class Service(val host: String, val version: String, val policy: String) {
    CMS("cms.cn-hangzhou.aliyuncs.com", "2019-01-01", "AliyunCloudMonitorReadOnlyAccess"),
    BSS("business.aliyuncs.com", "2017-12-14", "AliyunBSSReadOnlyAccess"),
}

internal object Acs3 {
    private const val algorithm = "ACS3-HMAC-SHA256"
    private fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    private fun sha256(value: String) =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).hex()
    val emptyHash = sha256("")

    private fun escape(value: String) = URLEncoder.encode(value, "UTF-8")
        .replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    fun query(params: Map<String, String>) = params.toSortedMap().entries.joinToString("&") {
        "${escape(it.key)}=${escape(it.value)}"
    }

    fun signature(query: String, headers: Map<String, String>, key: ByteArray): String {
        val sorted = headers.toSortedMap()
        val canonicalHeaders = sorted.entries.joinToString("") { "${it.key}:${it.value.trim()}\n" }
        val signed = sorted.keys.joinToString(";")
        val canonical = "POST\n/\n$query\n$canonicalHeaders\n$signed\n$emptyHash"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal("$algorithm\n${sha256(canonical)}".toByteArray()).hex()
    }

    fun request(service: Service, action: String, params: Map<String, String>, id: String, secret: String): Request {
        val headers = sortedMapOf(
            "host" to service.host,
            "x-acs-action" to action,
            "x-acs-content-sha256" to emptyHash,
            "x-acs-date" to Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
            "x-acs-signature-nonce" to UUID.randomUUID().toString(),
            "x-acs-version" to service.version,
        )
        val query = query(params)
        val signature = signature(query, headers, secret.toByteArray())
        val suffix = if (query.isEmpty()) "" else "?$query"
        return Request.Builder().url("https://${service.host}/$suffix").post(ByteArray(0).toRequestBody()).apply {
            headers.forEach { (name, value) -> header(name, value) }
            header("Accept", "application/json")
            header("Authorization", "$algorithm Credential=$id,SignedHeaders=${headers.keys.joinToString(";")},Signature=$signature")
        }.build()
    }
}

internal class MonitorFailure(val hint: String) : Exception(hint)

internal fun checkedResponse(service: Service, status: Int, text: String): JSONObject {
    val body = runCatching { JSONObject(text) }.getOrNull()
    val code = body?.optString("Code").orEmpty()
    if (status in 200..299 && body != null && body.optBoolean("Success", true) &&
        code in listOf("", "200", "Success", "OK")) return body
    val reason = "$code ${body?.optString("Message")}".lowercase()
    val hint = when {
        "signature" in reason || "accesskey" in reason || "invalidtimestamp" in reason ->
            "签名校验失败，请检查密钥与系统时间"
        status == 429 || "throttl" in reason || "flow control" in reason -> "请求受限，请稍后刷新"
        status == 403 || listOf("forbidden", "denied", "permission", "unauthor", "notauthorized",
            "not authorized", "nopermission", "noauth", "notauth", "权限").any { it in reason } ->
            "权限不足，请在 RAM 控制台为查询用户添加 ${service.policy}"
        else -> "查询失败（HTTP $status），请检查配置后刷新"
    }
    throw MonitorFailure(hint)
}

internal fun interface Rpc {
    fun call(service: Service, action: String, params: Map<String, String>): JSONObject
}

internal class AliyunRpc(private val id: String, private val secret: String) : Rpc {
    override fun call(service: Service, action: String, params: Map<String, String>): JSONObject {
        if (id.isBlank() || secret.isBlank()) throw MonitorFailure("请先配置查询密钥")
        val request = Acs3.request(service, action, params, id, secret)
        return client.newCall(request).execute().use {
            checkedResponse(service, it.code, it.body?.string().orEmpty())
        }
    }

    private companion object {
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(20, TimeUnit.SECONDS).build()
    }
}
