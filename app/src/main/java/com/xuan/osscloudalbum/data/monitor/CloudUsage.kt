package com.xuan.osscloudalbum.data.monitor

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

internal data class Bill(
    val payable: BigDecimal,
    val coupons: BigDecimal,
    val packages: Map<String, BigDecimal>,
    val currency: String,
)

internal data class Payments(val today: BigDecimal?, val month: BigDecimal, val currency: String)
internal data class Balance(val amount: BigDecimal, val currency: String)
internal data class MetricHistory(val through: Long, val points: Map<Long, Long>) {
    val usage: Usage = totals()

    private fun totals(): Usage {
        val day = through.beijingTime().toLocalDate()
        var month = Traffic()
        var today = Traffic()
        for ((time, bytes) in points) {
            val at = time.beijingTime()
            val delta = Traffic.delta(at.hour, bytes, false)
            month += delta
            if (at.toLocalDate() == day) today += delta
        }
        return Usage(day, today, month)
    }
}

private fun JSONObject.token() = optString("NextToken").takeUnless { it.isBlank() || it == "null" }
private fun JSONObject.decimal(key: String) = get(key).toString().replace(",", "").toBigDecimal()
private fun JSONObject.items() = when (val items = get("Items")) {
    is JSONArray -> items
    is JSONObject -> items.getJSONArray("Item")
    else -> error("Missing bill items")
}

private fun JSONArray.rows() = (0 until length()).asSequence().map { getJSONObject(it) }
private fun JSONObject.isOss() = optString("ProductCode", "oss").equals("oss", ignoreCase = true)

internal class CloudUsage(private val rpc: Rpc) {
    // All pages must succeed before replacing a snapshot. Guard against stuck cursors.
    private fun pages(params: Map<String, String>, fetch: (Map<String, String>) -> JSONObject) {
        val tokens = mutableSetOf<String>()
        var next = params
        while (true) {
            val token = fetch(next).token() ?: break
            check(tokens.add(token) && tokens.size < 100)
            next = params + ("NextToken" to token)
        }
    }

    fun metrics(bucket: String, now: Long, previous: MetricHistory?): MetricHistory {
        if (bucket.isBlank()) throw MonitorFailure("请先选择 Bucket")
        val first = now.beijingTime().toLocalDate().withDayOfMonth(1)
            .atStartOfDay(beijing).toInstant().toEpochMilli()
        // CMS uses (StartTime, EndTime]. Re-read the last hour for delayed samples.
        val prior = previous?.takeIf { it.through in first..now }
        val start = maxOf(first, (prior?.through ?: first) - 3_600_000)
        val points = prior?.points?.toMutableMap() ?: mutableMapOf()
        val params = mapOf(
            "Namespace" to "acs_oss_dashboard", "MetricName" to "InternetSend",
            "Dimensions" to JSONObject().put("BucketName", bucket).toString(),
            "Period" to "60", "Length" to "1440",
            "StartTime" to (start - 1).toString(), "EndTime" to now.toString(),
        )
        pages(params) { query ->
            val result = rpc.call(Service.CMS, "DescribeMetricList", query)
            val data = when (val raw = result.get("Datapoints")) {
                is JSONArray -> raw
                else -> JSONArray(raw.toString())
            }
            for (point in data.rows()) {
                if (point.optString("BucketName", bucket) != bucket) continue
                val time = point.getLong("timestamp")
                if (time !in start..now) continue
                val field = listOf("Sum", "Value", "Average", "Maximum").first { !point.isNull(it) }
                val bytes = point.getLong(field)
                check(bytes >= 0)
                points[time] = bytes
            }
            result
        }
        return MetricHistory(now, points)
    }

    private fun base(day: LocalDate) = mapOf(
        "BillingCycle" to YearMonth.from(day).toString(), "ProductCode" to "oss",
    )

    fun bill(day: LocalDate, daily: Boolean): Bill {
        val params = base(day) + mapOf(
            "Granularity" to if (daily) "DAILY" else "MONTHLY",
            "IsBillingItem" to "true", "MaxResults" to "300",
        ) + if (daily) mapOf("BillingDate" to day.toString()) else emptyMap()
        var payable = BigDecimal.ZERO
        var coupons = BigDecimal.ZERO
        var currency: String? = null
        val packages = mutableMapOf<String, BigDecimal>()
        pages(params) { query ->
            val data = rpc.call(Service.BSS, "DescribeInstanceBill", query).getJSONObject("Data")
            for (row in data.items().rows()) {
                if (!row.isOss()) continue
                if (daily && row.optString("BillingDate").let { it.isNotBlank() && it != day.toString() }) continue
                val unit = row.optString("Currency", "CNY")
                check(currency == null || currency == unit)
                currency = unit
                payable += row.decimal("PretaxAmount")
                if (!row.isNull("DeductedByCoupons")) coupons += row.decimal("DeductedByCoupons")
                // Resource packages are consumption units, never add these to cash discounts.
                val amount = row.optString("DeductedByResourcePackage").toBigDecimalOrNull()
                if (amount != null && amount.signum() != 0) {
                    val usageUnit = row.optString("UsageUnit").ifBlank { row.optString("BillingItem", "单位未知") }
                    packages[usageUnit] = (packages[usageUnit] ?: BigDecimal.ZERO) + amount
                }
            }
            data
        }
        return Bill(payable, coupons, packages, currency ?: "CNY")
    }

    // DescribeInstanceBill exposes payable amounts only. QueryBill reports settled payments.
    fun payments(day: LocalDate): Payments {
        var month = BigDecimal.ZERO
        var today: BigDecimal? = BigDecimal.ZERO
        var currency: String? = null
        var page = 0
        var received = 0
        do {
            check(++page <= 100)
            val params = base(day) + mapOf("PageNum" to page.toString(), "PageSize" to "300")
            val data = rpc.call(Service.BSS, "QueryBill", params).getJSONObject("Data")
            val items = data.items()
            for (row in items.rows()) {
                if (!row.isOss()) continue
                val unit = row.optString("PaymentCurrency").ifBlank { row.optString("Currency", "CNY") }
                check(currency == null || currency == unit)
                currency = unit
                val paid = row.decimal("PaymentAmount")
                month += paid
                val date = row.optString("PaymentTime").take(10)
                if (date == day.toString()) today = today?.plus(paid)
                else if (paid.signum() != 0 && date.length != 10) today = null
            }
            received += items.length()
            if (received >= data.getInt("TotalCount")) break
            check(items.length() > 0)
        } while (true)
        return Payments(today, month, currency ?: "CNY")
    }

    fun balance(): Balance {
        val data = rpc.call(Service.BSS, "QueryAccountBalance", emptyMap()).getJSONObject("Data")
        return Balance(data.decimal("AvailableAmount"), data.getString("Currency"))
    }
}
