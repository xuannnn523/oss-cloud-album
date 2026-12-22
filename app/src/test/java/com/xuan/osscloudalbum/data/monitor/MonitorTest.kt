package com.xuan.osscloudalbum.data.monitor

import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class MonitorTest {
    private val day = LocalDate.of(2026, 12, 22)
    private val midnight = day.atStartOfDay(beijing).toInstant().toEpochMilli()
    private val peak = midnight + 8 * 3_600_000L

    @Test fun canonicalEncodingAndHmacMatchIndependentDigest() {
        val query = Acs3.query(mapOf("B" to "+/=", "A" to "中 *~"))
        assertEquals("A=%E4%B8%AD%20%2A~&B=%2B%2F%3D", query)
        // Generic byte-vector, no AccessKey ID or account credentials.
        val headers = mapOf("x-acs-action" to "Read", "host" to "example.org")
        assertEquals("f93b1b0b171808d3144b9bd293762c7707cf096b0169ea13921bf847d84770ea",
            Acs3.signature(query, headers, ByteArray(32) { it.toByte() }))
    }

    @Test fun cumulativeBytesSurviveRestartAndRollOverByBeijingDate() {
        val usage = Usage(day.minusDays(1)).add(midnight - 1, GB, false)
            .add(midnight, GB, false).add(peak - 1, GB, true)
            .add(peak, GB, false).add(peak + 1, 15, true).add(peak + 1, -1, false)
        val restored = Usage.decode(usage.encode())
        assertEquals(usage, restored)
        assertEquals(Traffic(GB, GB, 15, GB), restored.today)
        assertEquals(0.75, restored.today.cost, 0.0)
        assertEquals(1.25, restored.month.cost, 0.0)
        assertEquals(3 * GB, restored.month.download)
        assertEquals(GB + 15, restored.month.upload)
        assertEquals(Traffic(), restored.asOf(day.plusDays(1)).today)
        assertEquals(Traffic(), restored.asOf(day.plusMonths(1)).month)
    }

    @Test fun metricPaginationDeduplicationAndLateCorrections() {
        var calls = 0
        val api = CloudUsage { service, action, params ->
            assertEquals(Service.CMS, service)
            assertEquals("DescribeMetricList", action)
            assertEquals("InternetSend", params["MetricName"])
            assertEquals("acs_oss_dashboard", params["Namespace"])
            assertEquals("album", JSONObject(params.getValue("Dimensions")).getString("BucketName"))
            when (calls++) {
                0 -> JSONObject().put("Datapoints", """[{"timestamp":${midnight - 60000},"Value":$GB},
                    {"timestamp":$midnight,"Sum":$GB,"Average":9}]""").put("NextToken", "next")
                1 -> {
                    assertEquals("next", params["NextToken"])
                    JSONObject("""{"Datapoints":[{"timestamp":$midnight,"Value":$GB},
                        {"timestamp":$peak,"Average":$GB},
                        {"timestamp":$peak,"BucketName":"other","Sum":42}]}""")
                }
                else -> {
                    assertEquals((peak - 3_600_001).toString(), params["StartTime"])
                    JSONObject("""{"Datapoints":[{"timestamp":$peak,"Sum":0}]}""")
                }
            }
        }
        val history = api.metrics("album", peak, null)
        assertEquals(0.75, history.usage.today.cost, 0.0)
        assertEquals(1.25, history.usage.month.cost, 0.0)
        val corrected = api.metrics("album", peak + 300_000, history).usage
        // Previous day 23:59 is peak. The late correction removes only today's 08:00 sample.
        assertEquals(Traffic(peak = GB, offPeak = GB), corrected.month)
        assertEquals(0.25, corrected.today.cost, 0.0)
        assertEquals(0.75, corrected.month.cost, 0.0)
    }

    @Test fun billUsesDailyDateAndSeparatesPackageUnitsCouponsAndPayable() {
        val api = CloudUsage { _, action, params ->
            assertEquals("DescribeInstanceBill", action)
            assertEquals("oss", params["ProductCode"])
            assertEquals("2026-12", params["BillingCycle"])
            if (params["Granularity"] == "DAILY") assertEquals(day.toString(), params["BillingDate"])
            else assertFalse("BillingDate" in params)
            if ("NextToken" in params) JSONObject("""{"Data":{"Items":[
                {"PretaxAmount":-0.1,"DeductedByResourcePackage":"8","UsageUnit":"次"},
                {"ProductCode":"ecs","PretaxAmount":20}]}}""")
            else JSONObject("""{"Data":{"NextToken":"page2","Items":[{"ProductCode":"oss",
                "PretaxAmount":0.3,"DeductedByCoupons":"0.01","DeductedByResourcePackage":"3.4","UsageUnit":"GB"}]}}""")
        }
        val bill = api.bill(day, true)
        assertEquals("0.2", bill.payable.toPlainString())
        assertEquals("0.01", bill.coupons.toPlainString())
        assertEquals(mapOf("GB" to "3.4".toBigDecimal(), "次" to 8.toBigDecimal()), bill.packages)
        assertEquals(bill, api.bill(day, false))
    }

    @Test fun settlementPagingAndBalanceParsing() {
        val api = CloudUsage { _, action, params ->
            if (action == "QueryAccountBalance") {
                JSONObject("""{"Data":{"AvailableAmount":"-1,234.56","Currency":"CNY","AvailableCashAmount":"10"}}""")
            } else {
                assertEquals("QueryBill", action)
                val date = if (params["PageNum"] == "1") day else day.minusDays(1)
                JSONObject("""{"Data":{"TotalCount":2,"Items":{"Item":[{"PaymentTime":"$date 12:00:00",
                    "PaymentAmount":0.1,"PretaxAmount":123,"Currency":"CNY"}]}}}""")
            }
        }
        val paid = api.payments(day)
        assertEquals("0.1", paid.today?.toPlainString())
        assertEquals("0.2", paid.month.toPlainString())
        assertEquals(Balance("-1234.56".toBigDecimal(), "CNY"), api.balance())
    }

    @Test fun incompletePaymentTimeIsNotReportedAsZeroPaidToday() {
        val api = CloudUsage { _, _, _ ->
            JSONObject("""{"Data":{"TotalCount":1,"Items":{"Item":[{"PaymentAmount":"12.34"}]}}}""")
        }
        val paid = api.payments(day)
        assertNull(paid.today)
        assertEquals("12.34", paid.month.toPlainString())
    }

    @Test fun repeatedCursorAndMalformedSamplesRejectPartialTotals() {
        val stuck = CloudUsage { _, _, _ -> JSONObject("""{"Datapoints":"[]","NextToken":"repeat"}""") }
        assertThrows(IllegalStateException::class.java) { stuck.metrics("album", peak, null) }
        val malformed = CloudUsage { _, _, _ ->
            JSONObject("""{"Datapoints":[{"timestamp":$midnight,"Sum":10},{"timestamp":$peak}]}""")
        }
        assertThrows(NoSuchElementException::class.java) { malformed.metrics("album", peak, null) }
    }

    @Test fun cacheSeparatesBucketsButSharesAccountBillsUntilMidnight() {
        val repository = MonitorRepository()
        val config = com.xuan.osscloudalbum.data.prefs.OssConfig()
        val settings = com.xuan.osscloudalbum.data.prefs.MonitorSettings("", "", 0.0, 0.0)
        val account = repository.queries(config, settings, day)
        assertSame(account.metrics("one"), account.metrics("one"))
        assertNotSame(account.metrics("one"), account.metrics("two"))
        assertSame(account.daily, repository.queries(config.copy(bucketName = "two"), settings, day).daily)
        assertNotSame(account.daily, repository.queries(config, settings, day.plusDays(1)).daily)
    }

    @Test fun permissionErrorsAreIsolatedAndDoNotEchoResponses() = runBlocking {
        val query = CachedQuery<JSONObject>(5)
        for (service in Service.entries) {
            query.refresh(if (service == Service.CMS) midnight else peak) {
                checkedResponse(service, 200, """{"Success":false,"Code":"Forbidden.RAM","Message":"private"}""")
            }
            val error = query.reading.value.error!!
            assertTrue(error.contains(service.policy))
            assertFalse(error.contains("private"))
        }
        val e = assertThrows(MonitorFailure::class.java) { checkedResponse(Service.BSS, 403, "denied") }
        assertTrue(e.hint.contains(Service.BSS.policy))
        val ok = checkedResponse(Service.CMS, 200, """{"Success":true,"Code":"200"}""")
        assertTrue(ok.getBoolean("Success"))
        assertEquals(GB, Usage(day).add(midnight, GB, false).today.download)
    }

    @Test fun failedAndParallelQueriesRespectMinimumCacheTime() = runBlocking {
        for (ttl in listOf(5, 30)) {
            val query = CachedQuery<Int>(ttl)
            var calls = 0
            List(10) { launch { query.refresh(midnight) { ++calls } } }.joinAll()
            query.refresh(midnight + ttl * 60_000 - 1) { ++calls }
            assertEquals(1, calls)
            query.refresh(midnight + ttl * 60_000) { ++calls; error("parse failed") }
            query.refresh(midnight + ttl * 60_000 + 1) { ++calls }
            assertEquals(2, calls)
            assertNotNull(query.reading.value.error)
            assertNull(query.reading.value.value)
        }
    }
}
