package com.xuan.osscloudalbum.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class MediaAccessState {
    FULL,
    PARTIAL,
    DENIED,
}

object FormatUtils {

    private val DAY_FORMATTER = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)
    private val SAME_YEAR_DAY_FORMATTER = DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA)
    private val FULL_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)

    fun checkMediaAccess(context: Context): MediaAccessState {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                val hasImages = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ) == PackageManager.PERMISSION_GRANTED
                val hasVideos = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_VIDEO,
                ) == PackageManager.PERMISSION_GRANTED

                if (hasImages && hasVideos) {
                    MediaAccessState.FULL
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    MediaAccessState.PARTIAL
                } else {
                    MediaAccessState.DENIED
                }
            }

            else -> {
                val hasRead = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
                val hasWrite = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }
                if (hasRead && hasWrite) MediaAccessState.FULL else MediaAccessState.DENIED
            }
        }
    }

    fun buildRequiredMediaPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.READ_MEDIA_IMAGES)
            list.add(Manifest.permission.READ_MEDIA_VIDEO)
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            list.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            list.add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
        return list.toTypedArray()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Generates brand-adaptive background keep-alive tips based on the running Android manufacturer.
     */
    fun getBrandKeepAliveGuide(batteryIgnored: Boolean): Pair<String, String> {
        val brand = Build.MANUFACTURER.lowercase(Locale.ROOT)
        val statusText = if (batteryIgnored) "已开启 ✓" else "未开启"
        return when {
            brand.contains("vivo") || brand.contains("iqoo") -> {
                "vivo / iQOO 后台不断线设置" to (
                    "1. 点击下方按钮允许忽略电池优化（当前：$statusText）\n" +
                        "2. 在「设置 → 电池 → 后台耗电管理」设为「允许后台高耗电」，并在「应用 → 权限管理 → 自启动」开启自启动\n" +
                        "3. 大批量上传时建议插电连 Wi-Fi，并在多任务界面将卡片下拉「加锁」"
                    )
            }

            brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") -> {
                "小米 / Redmi (澎湃OS / MIUI) 后台不断线设置" to (
                    "1. 点击下方按钮开启省电无限制（当前：$statusText）\n" +
                        "2. 在「应用设置 → 省电策略」选择「无限制」，并开启「后台自启动」\n" +
                        "3. 大批量上传时建议在多任务界面长按或下拉卡片「加锁」"
                    )
            }

            brand.contains("huawei") || brand.contains("honor") -> {
                "华为 / 荣耀 后台不断线设置" to (
                    "1. 点击下方按钮允许忽略电池优化（当前：$statusText）\n" +
                        "2. 在「设置 → 应用 → 应用启动管理」关闭本应用的自动管理，手动勾选「允许自启动 / 允许后台活动」\n" +
                        "3. 大批量上传时建议在多任务界面下拉卡片「加锁」"
                    )
            }

            brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") -> {
                "OPPO / 一加 / realme 后台不断线设置" to (
                    "1. 点击下方按钮允许忽略电池优化（当前：$statusText）\n" +
                        "2. 在「应用详情 → 耗电管理」开启「完全允许后台行为」与「允许自启动」\n" +
                        "3. 大批量上传时建议在多任务界面点击右上角菜单「锁定」"
                    )
            }

            brand.contains("samsung") -> {
                "三星 (One UI) 后台不断线设置" to (
                    "1. 点击下方按钮开启电池「不受限制」（当前：$statusText）\n" +
                        "2. 在「设置 → 设备维护 → 电池 → 后台使用限制」确保本应用未被放入休眠列表"
                    )
            }

            else -> {
                "Android 后台稳定传输设置（${Build.MANUFACTURER}）" to (
                    "1. 点击下方按钮允许忽略电池优化（当前：$statusText）\n" +
                        "2. 在系统「应用详情 → 电池/省电管理」中将本应用设为「无限制 / 允许后台运行」\n" +
                        "3. 首次上传几十 GB 大容量相册时，建议插上充电器连接 Wi-Fi 并在后台多任务界面锁定卡片"
                    )
            }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDuration(durationMillis: Long): String {
        val totalSec = (durationMillis / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun epochDayKey(epochMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toEpochDay()
    }

    fun formatTimelineDateHeader(epochMillis: Long): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when {
            date == today -> "今天"
            date == today.minusDays(1) -> "昨天"
            date.year == today.year -> date.format(SAME_YEAR_DAY_FORMATTER)
            else -> date.format(DAY_FORMATTER)
        }
    }

    fun formatFastScrollBubbleDate(epochMillis: Long): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        val fullDate = date.format(DAY_FORMATTER)
        return when {
            date == today -> "今天 · ${date.monthValue}月${date.dayOfMonth}日"
            date == today.minusDays(1) -> "昨天 · ${date.monthValue}月${date.dayOfMonth}日"
            else -> fullDate
        }
    }

    fun formatFullDateTime(epochMillis: Long): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(FULL_TIME_FORMATTER)
    }
}
