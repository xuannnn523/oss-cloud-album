package com.xuan.osscloudalbum.data.monitor

import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrafficMeterTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun countsNetworkBodiesOnlyAndIgnoresErrorsAndCacheHits() {
        MockWebServer().use { server ->
            var down = 0L
            var up = 0L
            val cache = Cache(folder.newFolder(), 1_000_000)
            val client = OkHttpClient.Builder().cache(cache)
                .addNetworkInterceptor(MeterInterceptor({ "album" }) { _, bytes, upload ->
                    if (upload) up += bytes else down += bytes
                }).build()
            server.enqueue(MockResponse().setBody("hello").setHeader("Cache-Control", "max-age=3600"))
            server.enqueue(MockResponse().setResponseCode(206).setBody("ab"))
            server.enqueue(MockResponse().setResponseCode(403).setBody("denied"))
            server.enqueue(MockResponse().setResponseCode(200))
            fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build())
                .execute().use { it.body!!.string() }
            assertEquals("hello", get("/image"))
            assertEquals("hello", get("/image"))
            assertEquals("ab", get("/range"))
            assertEquals("denied", get("/missing"))
            val put = Request.Builder().url(server.url("/object")).put(ByteArray(65539).toRequestBody()).build()
            client.newCall(put).execute().close()
            assertEquals(4, server.requestCount)
            assertEquals(7L, down)
            assertEquals(65539L, up)
            cache.close()
        }
    }

    @Test fun retriedBytesAreCountedWithoutChargingTheWholeFileForPartialReads() {
        MockWebServer().use { server ->
            var down = 0L
            var up = 0L
            val client = OkHttpClient.Builder()
                .addNetworkInterceptor(MeterInterceptor({ "album" }) { _, n, upload ->
                    if (upload) up += n else down += n
                }).build()
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse())
            val put = Request.Builder().url(server.url("/part")).put(ByteArray(42).toRequestBody()).build()
            repeat(2) { client.newCall(put).execute().close() }
            assertEquals(84L, up)
            server.enqueue(MockResponse().setBody("x".repeat(512 * 1024)))
            client.newCall(Request.Builder().url(server.url("/video")).build()).execute().use {
                it.body!!.source().readByte()
            }
            assertTrue(down in 1 until 512L * 1024)
        }
    }

    @Test fun meteringFailureDoesNotBreakTransfer() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val client = OkHttpClient.Builder()
                .addNetworkInterceptor(MeterInterceptor({ "album" }) { _, _, _ -> error("storage") })
                .build()
            val request = Request.Builder().url(server.url("/")).put("hello".toRequestBody()).build()
            client.newCall(request).execute().use { assertEquals("ok", it.body!!.string()) }
        }
    }

    @Test fun internalEndpointsAreExcluded() {
        assertFalse(externalHost("album.oss-cn-hangzhou-internal.aliyuncs.com"))
        assertTrue(externalHost("album.oss-cn-hangzhou.aliyuncs.com"))
        assertTrue(externalHost("album.oss-accelerate.aliyuncs.com"))
    }

    @Test fun aggregateUsageSumsAllBucketsAndRollsOverStaleDates() {
        val today = java.time.LocalDate.of(2026, 12, 22)
        val yesterday = today.minusDays(1)
        val lastMonth = today.minusMonths(1)
        val usages = mapOf(
            "album" to Usage(today, today = Traffic(peak = GB), month = Traffic(peak = 2 * GB)),
            "backup" to Usage(yesterday, today = Traffic(offPeak = GB), month = Traffic(offPeak = 3 * GB)),
            "old" to Usage(lastMonth, today = Traffic(peak = 5 * GB), month = Traffic(peak = 5 * GB)),
        )
        val total = aggregateUsage(usages, today)
        assertEquals(today, total.day)
        assertEquals(Traffic(peak = GB), total.today)
        assertEquals(Traffic(peak = 2 * GB, offPeak = 3 * GB), total.month)
        assertEquals(0.50, total.today.cost, 0.0)
        assertEquals(1.75, total.month.cost, 0.0)
    }
}
