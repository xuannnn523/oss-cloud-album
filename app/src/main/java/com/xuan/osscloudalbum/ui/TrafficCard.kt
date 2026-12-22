package com.xuan.osscloudalbum.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuan.osscloudalbum.data.monitor.*
import com.xuan.osscloudalbum.data.prefs.MonitorSettings
import com.xuan.osscloudalbum.data.prefs.OssConfig
import com.xuan.osscloudalbum.ui.theme.*
import com.xuan.osscloudalbum.util.FormatUtils.formatBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun TrafficCard(viewModel: AlbumViewModel, config: OssConfig, modifier: Modifier) {
    val glass = LocalMacGlass.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val settings by viewModel.monitorSettings.collectAsState()
    val counters by viewModel.localUsage.collectAsState()
    val day by produceState(LocalDate.now(beijing)) {
        while (true) {
            val tomorrow = LocalDate.now(beijing).plusDays(1).atStartOfDay(beijing)
            delay((tomorrow.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1))
            value = LocalDate.now(beijing)
        }
    }
    val local = counters[config.bucketName]?.asOf(day) ?: Usage(day)
    Column(modifier) {
        GlassSectionLabel(text = "流量与费用")
        Spacer(Modifier.height(6.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Heading("本地实时 · 今日下载")
                        Text("${formatBytes(local.today.download)}   约 ${local.today.price()}",
                            color = glass.accent, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    }
                    GlassPillChip(if (expanded) "收起" else "查看详情", expanded, { expanded = !expanded })
                }
                if (settings.limitGb > 0 && local.month.download >= settings.limitGb * GB) {
                    Note("本月下载已达到 ${settings.limitGb} GB 提醒值", true)
                }
                if (expanded) {
                    Note("${config.bucketName.ifBlank { "未选择 Bucket" }} · 本机自启用统计起")
                    UsageLines(local, uploads = true)
                    Note("北京时间 · 忙时 08–24 时 ¥0.50/GB，闲时 00–08 时 ¥0.25/GB。仅估算公网下载。")
                    GlassDivider()
                    val account = remember(config, settings, day) {
                        viewModel.monitoring.queries(config, settings, day)
                    }
                    CloudReadings(account, config.bucketName, day, settings.minimumBalance)
                    GlassDivider()
                    MonitorForm(settings, viewModel::saveMonitor)
                }
            }
        }
    }
}

private fun Traffic.price() = String.format(Locale.US, "¥%.4f", cost)
private fun BigDecimal.display() = stripTrailingZeros().toPlainString()

@Composable
private fun Heading(text: String) {
    Text(text, color = LocalMacGlass.current.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Note(text: String, warning: Boolean = false) {
    val glass = LocalMacGlass.current
    Text(text, color = if (warning) glass.danger else glass.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
private fun UsageLines(usage: Usage, uploads: Boolean) {
    for ((label, value) in listOf("今日" to usage.today, "本月" to usage.month)) {
        Column {
            Heading("$label  ↓ ${formatBytes(value.download)}    约 ${value.price()}")
            Note("下载   忙 ${formatBytes(value.peak)}  ·  闲 ${formatBytes(value.offPeak)}")
            if (uploads) Note("上传 ${formatBytes(value.upload)}   忙 ${formatBytes(value.peakUpload)}  ·  闲 ${formatBytes(value.offPeakUpload)}")
        }
    }
}

@Composable
private fun CloudReadings(account: AccountQueries, bucket: String, day: LocalDate, minimum: Double) {
    val metrics = remember(account, bucket) { account.metrics(bucket) }
    var request by remember { mutableIntStateOf(0) }
    var checked by remember(account, metrics) { mutableStateOf("") }
    LaunchedEffect(account, metrics, request) {
        while (true) {
            val now = System.currentTimeMillis()
            if (now.beijingTime().toLocalDate() != day) break
            launch { metrics.refresh(now) { account.api.metrics(bucket, now, it) } }
            launch { account.daily.refresh(now) { account.api.bill(day, daily = true) } }
            launch { account.monthly.refresh(now) { account.api.bill(day, daily = false) } }
            launch { account.payments.refresh(now) { account.api.payments(day) } }
            launch { account.balance.refresh(now) { account.api.balance() } }
            if (request > 0) checked = "已于 ${now.beijingTime().toLocalTime().withNano(0)} 检查缓存，未过期的数据继续沿用。"
            delay(300_000)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Heading("云端监控估算 · 约延迟 1 分钟")
            Note("当前 Bucket 的全部公网流出")
        }
        GlassPillChip("刷新", false, { request++ })
    }
    if (checked.isNotEmpty()) Note(checked)
    ShowQuery(metrics) {
        if (it.points.isEmpty()) Note("暂无监控数据") else UsageLines(it.usage, uploads = false)
    }
    GlassDivider()
    Heading("官方账单实扣 · 约延迟 1–3 小时")
    Note("查询账号的全部 OSS 费用，实扣按本账期付款时间统计。")
    ShowQuery(account.payments, "实扣") {
        Heading("实扣  今日 ${it.today?.display() ?: "—"}  ·  本月 ${it.month.display()} ${it.currency}")
    }
    ShowQuery(account.daily, "今日账单") { BillLine("今日", it) }
    ShowQuery(account.monthly, "本月账单") { BillLine("本月", it) }
    ShowQuery(account.balance, "账户余额") {
        Heading("可用余额   ${it.amount.display()} ${it.currency}")
        if (minimum > 0 && it.amount <= BigDecimal.valueOf(minimum)) Note("可用余额已低于或等于提醒值", true)
    }
    Note("监控缓存 5 分钟，账单与余额缓存 30 分钟。刷新时仅查询已过期的数据。")
}

@Composable
private fun <T : Any> ShowQuery(query: CachedQuery<T>, label: String = "云监控", content: @Composable (T) -> Unit) {
    val result by query.reading.collectAsState()
    val value = result.value
    when {
        result.loading || result.timestamp == 0L -> Note("$label 查询中…")
        value != null -> {
            content(value)
            Note("$label · ${result.timestamp.beijingTime().toLocalTime().withNano(0)} 更新")
        }
        else -> Note("$label · ${result.error}", true)
    }
}

@Composable
private fun BillLine(label: String, bill: Bill) {
    Note("$label 应付 ${bill.payable.display()} · 券抵扣 ${bill.coupons.display()} ${bill.currency}")
    if (bill.packages.isNotEmpty()) {
        Note("资源包抵扣 " + bill.packages.entries.joinToString("、") { "${it.value.display()} ${it.key}" })
    }
}

@Composable
private fun MonitorForm(settings: MonitorSettings, save: (MonitorSettings) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    GlassPillChip("提醒与只读密钥", edit, { edit = !edit })
    if (!edit) return
    var limit by remember(settings) { mutableStateOf(settings.limitGb.toString()) }
    var balance by remember(settings) { mutableStateOf(settings.minimumBalance.toString()) }
    var id by remember(settings) { mutableStateOf(settings.id) }
    var secret by remember(settings) { mutableStateOf(settings.secret) }
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Note("填 0 关闭提醒。余额按查询账号币种计算。")
    OutlinedTextField(limit, { limit = it }, label = { Text("每月下载上限（GB）") },
        singleLine = true, keyboardOptions = decimal, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(balance, { balance = it }, label = { Text("可用余额下限") },
        singleLine = true, keyboardOptions = decimal, modifier = Modifier.fillMaxWidth())
    Note("两项均留空时复用 OSS 密钥。独立密钥仅用于查询，建议使用同账号的只读 RAM 用户。")
    OutlinedTextField(id, { id = it }, label = { Text("监控 AccessKey ID") },
        singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(secret, { secret = it }, label = { Text("监控 AccessKey Secret") },
        singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    val gb = limit.toDoubleOrNull()
    val min = balance.toDoubleOrNull()
    when {
        gb == null || min == null || !gb.isFinite() || !min.isFinite() || gb < 0 || min < 0 ->
            Note("请输入非负数", true)
        id.isBlank() != secret.isBlank() -> Note("请同时填写或同时清空两项密钥", true)
        else -> GlassPillChip("保存", true, {
            save(MonitorSettings(id.trim(), secret.trim(), gb, min))
            edit = false
        })
    }
}
