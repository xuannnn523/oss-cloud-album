package com.xuan.osscloudalbum.data.monitor

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal val beijing = ZoneId.of("Asia/Shanghai")
internal fun Long.beijingTime() = Instant.ofEpochMilli(this).atZone(beijing)
internal const val GB = 1L shl 30

internal data class Traffic(
    val peak: Long = 0,
    val offPeak: Long = 0,
    val peakUpload: Long = 0,
    val offPeakUpload: Long = 0,
) {
    val download get() = peak + offPeak
    val upload get() = peakUpload + offPeakUpload
    val cost get() = (peak * 0.50 + offPeak * 0.25) / GB

    operator fun plus(other: Traffic) = Traffic(
        peak + other.peak, offPeak + other.offPeak,
        peakUpload + other.peakUpload, offPeakUpload + other.offPeakUpload,
    )

    companion object {
        fun delta(hour: Int, bytes: Long, upload: Boolean) = when {
            upload && hour < 8 -> Traffic(offPeakUpload = bytes)
            upload -> Traffic(peakUpload = bytes)
            hour < 8 -> Traffic(offPeak = bytes)
            else -> Traffic(peak = bytes)
        }
    }
}

internal data class Usage(val day: LocalDate, val today: Traffic = Traffic(), val month: Traffic = Traffic()) {
    fun asOf(date: LocalDate) = when {
        date == day -> this
        date.withDayOfMonth(1) == day.withDayOfMonth(1) -> Usage(date, month = month)
        else -> Usage(date)
    }

    fun add(time: Long, bytes: Long, upload: Boolean): Usage {
        if (bytes <= 0) return this
        val local = time.beijingTime()
        val base = asOf(local.toLocalDate())
        val delta = Traffic.delta(local.hour, bytes, upload)
        return base.copy(today = base.today + delta, month = base.month + delta)
    }

    fun encode() = listOf(
        day, today.peak, today.offPeak, today.peakUpload, today.offPeakUpload,
        month.peak, month.offPeak, month.peakUpload, month.offPeakUpload,
    ).joinToString(",")

    companion object {
        fun decode(raw: String): Usage {
            val parts = raw.split(",")
            fun traffic(i: Int) = Traffic(
                parts[i].toLong(), parts[i + 1].toLong(), parts[i + 2].toLong(), parts[i + 3].toLong(),
            )
            return Usage(LocalDate.parse(parts.first()), traffic(1), traffic(5))
        }
    }
}

internal fun aggregateUsage(usages: Map<String, Usage>, date: LocalDate): Usage {
    var today = Traffic()
    var month = Traffic()
    for (usage in usages.values) {
        val current = usage.asOf(date)
        today += current.today
        month += current.month
    }
    return Usage(date, today, month)
}
