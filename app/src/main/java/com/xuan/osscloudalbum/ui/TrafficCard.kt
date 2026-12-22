package com.xuan.osscloudalbum.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuan.osscloudalbum.data.monitor.AccountQueries
import com.xuan.osscloudalbum.data.monitor.Bill
import com.xuan.osscloudalbum.data.monitor.CachedQuery
import com.xuan.osscloudalbum.data.monitor.GB
import com.xuan.osscloudalbum.data.monitor.Traffic
import com.xuan.osscloudalbum.data.monitor.Usage
import com.xuan.osscloudalbum.data.monitor.aggregateUsage
import com.xuan.osscloudalbum.data.monitor.beijing
import com.xuan.osscloudalbum.data.monitor.beijingTime
import com.xuan.osscloudalbum.data.prefs.AliyunRegions
import com.xuan.osscloudalbum.data.prefs.MonitorSettings
import com.xuan.osscloudalbum.data.prefs.OssConfig
import com.xuan.osscloudalbum.ui.theme.GlassActionButton
import com.xuan.osscloudalbum.ui.theme.GlassCard
import com.xuan.osscloudalbum.ui.theme.GlassDivider
import com.xuan.osscloudalbum.ui.theme.GlassPillChip
import com.xuan.osscloudalbum.ui.theme.GlassSectionLabel
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.MacSettingIconBadge
import com.xuan.osscloudalbum.util.FormatUtils.formatBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageAndBillingOverviewCard(
    viewModel: AlbumViewModel,
    config: OssConfig,
    onOpenStorageManager: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalMacGlass.current
    val settings by viewModel.monitorSettings.collectAsState()
    val counters by viewModel.localUsage.collectAsState()
    val day by produceState(LocalDate.now(beijing)) {
        while (true) {
            val tomorrow = LocalDate.now(beijing).plusDays(1).atStartOfDay(beijing)
            delay((tomorrow.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1))
            value = LocalDate.now(beijing)
        }
    }
    val local = remember(counters, day) { aggregateUsage(counters, day) }
    val hasQueryKey = config.hasCredentials || (settings.id.isNotBlank() && settings.secret.isNotBlank())
    val account = remember(config.accessKeyId, config.accessKeySecret, settings.id, settings.secret, day) {
        viewModel.monitoring.queries(config, settings, day)
    }

    var refreshNonce by remember { mutableIntStateOf(0) }
    var showDetailsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(account, hasQueryKey, refreshNonce) {
        if (!hasQueryKey) return@LaunchedEffect
        var force = refreshNonce > 0
        while (true) {
            val now = System.currentTimeMillis()
            if (now.beijingTime().toLocalDate() != day) break
            val useForce = force
            force = false
            launch { account.metrics.refresh(now, useForce) { account.api.metrics(now, it) } }
            launch { account.daily.refresh(now, useForce) { account.api.bill(day, daily = true) } }
            launch { account.monthly.refresh(now, useForce) { account.api.bill(day, daily = false) } }
            launch { account.payments.refresh(now, useForce) { account.api.payments(day) } }
            launch { account.balance.refresh(now, useForce) { account.api.balance() } }
            launch { account.coupons.refresh(now, useForce) { account.api.cashCoupons() } }
            delay(300_000)
        }
    }

    val metricsReading by account.metrics.reading.collectAsState()
    val dailyReading by account.daily.reading.collectAsState()
    val monthlyReading by account.monthly.reading.collectAsState()
    val paymentsReading by account.payments.reading.collectAsState()
    val balanceReading by account.balance.reading.collectAsState()
    val couponsReading by account.coupons.reading.collectAsState()

    val isLoadingAny = hasQueryKey && listOf(
        metricsReading,
        dailyReading,
        monthlyReading,
        paymentsReading,
        balanceReading,
        couponsReading,
    ).any { it.loading }

    val effectiveUsage = metricsReading.value?.usage ?: local
    val trafficPrimary = formatBytes(effectiveUsage.month.download)
    val trafficSub = "今日 ${formatBytes(effectiveUsage.today.download)}"

    val monthlyBill = monthlyReading.value
    val payments = paymentsReading.value
    val (costPrimary, costSub) = when {
        monthlyBill != null -> {
            val sub = if (payments != null && payments.month.signum() > 0) {
                "实扣 ${formatMoney(payments.month, payments.currency)}"
            } else {
                "官方账单"
            }
            formatMoney(monthlyBill.payable, monthlyBill.currency) to sub
        }
        payments != null -> formatMoney(payments.month, payments.currency) to "官方实扣"
        else -> "约 ${formatEstimateShort(effectiveUsage.month.cost)}" to "本机估费"
    }

    val coupons = couponsReading.value
    val (couponPrimary, couponSub, couponUnauthorized) = when {
        coupons != null -> Triple(
            formatMoney(coupons.totalBalance, coupons.currency),
            if (coupons.count > 0) "${coupons.count} 张可用" else "可用总额",
            false,
        )
        !hasQueryKey -> Triple("—", "待配置", false)
        couponsReading.loading || couponsReading.timestamp == 0L -> Triple("…", "查询中", false)
        else -> Triple("未授权", "代金券", true)
    }

    val allErrors = listOfNotNull(
        metricsReading.error,
        dailyReading.error,
        monthlyReading.error,
        paymentsReading.error,
        balanceReading.error,
        couponsReading.error,
    )
    val overLimit = settings.limitGb > 0 && effectiveUsage.month.download >= settings.limitGb * GB
    val lowBalance = balanceReading.value != null &&
        settings.minimumBalance > 0 &&
        balanceReading.value!!.amount <= BigDecimal.valueOf(settings.minimumBalance)

    val footerHint: Pair<String, Boolean>? = when {
        overLimit -> "本月总流量已达 ${settings.limitGb} GB 提醒阈值" to true
        lowBalance -> "账户可用余额低于提醒下限，点击查看详情" to true
        hasQueryKey && allErrors.any { "RAM" in it || "权限" in it } ->
            "补全 RAM 只读权限以查看云端账单与优惠券" to false
        hasQueryKey && allErrors.isNotEmpty() ->
            "部分云端数据暂不可用，点击查看详情或刷新" to false
        else -> null
    }

    Column(modifier = modifier) {
        GlassSectionLabel(text = "存储与费用")
        Spacer(modifier = Modifier.height(6.dp))
        GlassCard(
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Upper section: Current storage bucket & quick switcher entry
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStorageManager)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MacSettingIconBadge(
                    icon = Icons.Default.Cloud,
                    tintColor = glass.accent,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = config.bucketAlias.ifBlank { config.bucketName }.ifBlank { "未连接阿里云 OSS" },
                        color = glass.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (config.isConfigured) {
                            formatRegionShort(config.endpoint)
                        } else {
                            "点击配置 Bucket 与密钥"
                        },
                        color = glass.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (config.isConfigured) "切换" else "配置",
                    color = glass.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = glass.accent,
                    modifier = Modifier.size(18.dp),
                )
            }

            GlassDivider()

            // Lower section: 3-column account-wide dashboard + compact refresh button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDetailsSheet = true }
                    .padding(start = 16.dp, end = 16.dp, top = 11.dp, bottom = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "全账号概览",
                        color = glass.textTertiary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (hasQueryKey) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(glass.pillFill)
                                .clickable(enabled = !isLoadingAny) { refreshNonce++ },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isLoadingAny) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.8.dp,
                                    color = glass.accent,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "刷新监控数据",
                                    tint = glass.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DashboardMetricCell(
                        label = "本月总流量",
                        value = trafficPrimary,
                        subtitle = trafficSub,
                        valueColor = glass.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    VerticalMetricDivider()
                    DashboardMetricCell(
                        label = "本月费用",
                        value = costPrimary,
                        subtitle = costSub,
                        valueColor = glass.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    VerticalMetricDivider()
                    DashboardMetricCell(
                        label = "优惠券",
                        value = couponPrimary,
                        subtitle = couponSub,
                        valueColor = if (couponUnauthorized) glass.textTertiary else glass.accent,
                        isLightBadge = couponUnauthorized,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (footerHint != null) {
                    val (hintText, isAlert) = footerHint
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isAlert) glass.danger.copy(alpha = 0.10f)
                                else glass.pillFill
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = hintText,
                            color = if (isAlert) glass.danger else glass.textSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = if (isAlert) glass.danger else glass.textTertiary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }

    if (showDetailsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDetailsSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BillingDetailsSheetContent(
                account = account,
                local = local,
                settings = settings,
                hasQueryKey = hasQueryKey,
                isLoadingAny = isLoadingAny,
                onRefresh = { refreshNonce++ },
                onSaveMonitor = viewModel::saveMonitor,
            )
        }
    }
}

@Composable
private fun DashboardMetricCell(
    label: String,
    value: String,
    subtitle: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    isLightBadge: Boolean = false,
) {
    val glass = LocalMacGlass.current
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            color = glass.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        if (isLightBadge) {
            Text(
                text = value,
                color = glass.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(glass.pillFill)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        } else {
            Text(
                text = value,
                color = valueColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            color = glass.textTertiary,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VerticalMetricDivider() {
    val glass = LocalMacGlass.current
    Box(
        modifier = Modifier
            .width(0.7.dp)
            .height(32.dp)
            .background(glass.divider),
    )
}

@Composable
private fun BillingDetailsSheetContent(
    account: AccountQueries,
    local: Usage,
    settings: MonitorSettings,
    hasQueryKey: Boolean,
    isLoadingAny: Boolean,
    onRefresh: () -> Unit,
    onSaveMonitor: (MonitorSettings) -> Unit,
) {
    val glass = LocalMacGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "流量与账单详情",
                color = glass.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (hasQueryKey) {
                GlassPillChip(
                    text = if (isLoadingAny) "刷新中…" else "刷新",
                    selected = false,
                    leadingIcon = Icons.Default.Refresh,
                    onClick = { if (!isLoadingAny) onRefresh() },
                )
            }
        }

        // 1. Account-wide traffic (Cloud CMS + Local all-bucket)
        SheetSectionCard(title = "全账号公网流量") {
            if (hasQueryKey) {
                ShowQuery(account.metrics, "云监控（全账号）") { history ->
                    if (history.points.isEmpty()) {
                        Note("暂无云监控流量记录")
                    } else {
                        UsageLines(history.usage, uploads = false)
                    }
                }
                GlassDivider()
            }
            Heading("本机统计 · 全部 Bucket 汇总")
            UsageLines(local, uploads = true)
            Note("北京时间 · 忙时 08–24 时 ¥0.50/GB，闲时 00–08 时 ¥0.25/GB（仅估算公网下载）。")
        }

        // 2. Official billing & account balance
        if (hasQueryKey) {
            SheetSectionCard(title = "官方账单与余额") {
                Note("统计全账号 OSS 费用，官方账单通常存在 1–3 小时延迟。")
                ShowQuery(account.payments, "实扣") { paid ->
                    Heading(
                        "实扣  今日 ${paid.today?.let { formatMoney(it, paid.currency) } ?: "—"}  ·  本月 ${formatMoney(paid.month, paid.currency)}",
                    )
                }
                ShowQuery(account.daily, "今日账单") { BillLine("今日", it) }
                ShowQuery(account.monthly, "本月账单") { BillLine("本月", it) }
                ShowQuery(account.balance, "账户余额") { bal ->
                    Heading("可用余额  ${formatMoney(bal.amount, bal.currency)}")
                    if (settings.minimumBalance > 0 && bal.amount <= BigDecimal.valueOf(settings.minimumBalance)) {
                        Note("可用余额已低于或等于提醒下限", warning = true)
                    }
                }
            }

            // 3. Available cash coupons
            SheetSectionCard(title = "可用优惠券（代金券）") {
                ShowQuery(account.coupons, "代金券") { data ->
                    Heading("可用总额  ${formatMoney(data.totalBalance, data.currency)}（${data.count} 张）")
                    if (data.items.isEmpty()) {
                        Note("当前账号暂无有效可用代金券")
                    } else {
                        data.items.forEach { coupon ->
                            val product = coupon.applicableProducts.ifBlank { "通用" }
                            val expiry = coupon.expiryTime.ifBlank { "—" }
                            Note("• ${formatMoney(coupon.balance, data.currency)}  ·  有效期至 $expiry  ·  $product")
                        }
                    }
                }
            }

            // 4. Concise RAM permission guide
            SheetSectionCard(title = "RAM 只读授权说明") {
                Note("在阿里云 RAM 控制台为当前 AccessKey 对应用户授予以下 2 条系统只读策略即可查看全账号流量、账单与优惠券：")
                Note("1. AliyunCloudMonitorReadOnlyAccess（云监控只读）")
                Note("2. AliyunBSSReadOnlyAccess（费用账单与优惠券只读）")
                Note("添加权限后点击右上角「刷新」即可立即生效。")
            }
        }

        // 5. Threshold alerts & optional read-only AK/SK
        SheetSectionCard(title = "阈值提醒与独立只读密钥") {
            MonitorForm(settings = settings, save = onSaveMonitor)
        }
    }
}

@Composable
private fun SheetSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val glass = LocalMacGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (glass.isDark) 0.48f else 0.55f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = glass.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

private fun formatRegionShort(endpoint: String): String {
    AliyunRegions.presets.firstOrNull { it.endpoint.equals(endpoint, ignoreCase = true) }?.let {
        return it.label
    }
    return endpoint
        .removePrefix("https://")
        .removePrefix("http://")
        .removeSuffix(".aliyuncs.com")
        .ifBlank { "自定义地域" }
}

private fun formatMoney(amount: BigDecimal, currency: String): String {
    val symbol = if (currency.equals("CNY", ignoreCase = true) || currency.isBlank()) "¥" else "$currency "
    val formatted = amount.setScale(2, RoundingMode.HALF_UP).toPlainString()
    return "$symbol$formatted"
}

private fun formatEstimateShort(cost: Double): String =
    String.format(Locale.US, "¥%.2f", cost)

private fun Traffic.priceDetail(): String =
    String.format(Locale.US, "¥%.4f", cost)

private fun BigDecimal.display(): String = stripTrailingZeros().toPlainString()

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        color = LocalMacGlass.current.textPrimary,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun Note(text: String, warning: Boolean = false, modifier: Modifier = Modifier) {
    val glass = LocalMacGlass.current
    Text(
        text = text,
        color = if (warning) glass.danger else glass.textSecondary,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        modifier = modifier,
    )
}

@Composable
private fun UsageLines(usage: Usage, uploads: Boolean) {
    for ((label, value) in listOf("今日" to usage.today, "本月" to usage.month)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Heading("$label  ↓ ${formatBytes(value.download)}   约 ${value.priceDetail()}")
            Note("下载  忙 ${formatBytes(value.peak)} · 闲 ${formatBytes(value.offPeak)}")
            if (uploads) {
                Note("上传  ${formatBytes(value.upload)}（忙 ${formatBytes(value.peakUpload)} · 闲 ${formatBytes(value.offPeakUpload)}）")
            }
        }
    }
}

@Composable
private fun <T : Any> ShowQuery(
    query: CachedQuery<T>,
    label: String,
    content: @Composable (T) -> Unit,
) {
    val result by query.reading.collectAsState()
    val value = result.value
    when {
        result.loading || result.timestamp == 0L -> Note("$label 查询中…")
        value != null -> {
            content(value)
            Note("$label · ${result.timestamp.beijingTime().toLocalTime().withNano(0)} 更新")
        }
        else -> Note("$label · ${result.error ?: "暂不可用"}", warning = true)
    }
}

@Composable
private fun BillLine(label: String, bill: Bill) {
    Note("$label 应付 ${formatMoney(bill.payable, bill.currency)} · 券抵扣 ${formatMoney(bill.coupons, bill.currency)}")
    if (bill.packages.isNotEmpty()) {
        Note("资源包抵扣 " + bill.packages.entries.joinToString("、") { "${it.value.display()} ${it.key}" })
    }
}

@Composable
private fun MonitorForm(
    settings: MonitorSettings,
    save: (MonitorSettings) -> Unit,
) {
    var edit by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Note(
            text = if (settings.id.isNotBlank()) "已配置独立只读查询密钥"
            else "当前复用 OSS 密钥查询，可按需配置独立只读密钥",
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        GlassPillChip(if (edit) "收起" else "配置", edit, { edit = !edit })
    }
    AnimatedVisibility(visible = edit) {
        var limit by remember(settings) { mutableStateOf(settings.limitGb.toString()) }
        var balance by remember(settings) { mutableStateOf(settings.minimumBalance.toString()) }
        var id by remember(settings) { mutableStateOf(settings.id) }
        var secret by remember(settings) { mutableStateOf(settings.secret) }
        val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        Column(
            modifier = Modifier.padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Note("填 0 关闭对应提醒；两项密钥均留空时复用主 OSS 密钥。")
            OutlinedTextField(
                value = limit,
                onValueChange = { limit = it },
                label = { Text("每月下载上限（GB）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = decimal,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = balance,
                onValueChange = { balance = it },
                label = { Text("可用余额下限") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = decimal,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = id,
                onValueChange = { id = it },
                label = { Text("独立监控 AccessKey ID（选填）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it },
                label = { Text("独立监控 AccessKey Secret（选填）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            val gb = limit.toDoubleOrNull()
            val min = balance.toDoubleOrNull()
            when {
                gb == null || min == null || !gb.isFinite() || !min.isFinite() || gb < 0 || min < 0 ->
                    Note("请输入非负数", warning = true)
                id.isBlank() != secret.isBlank() ->
                    Note("请同时填写或同时清空两项密钥", warning = true)
                else -> GlassActionButton(
                    text = "保存监控配置",
                    onClick = {
                        save(MonitorSettings(id.trim(), secret.trim(), gb, min))
                        edit = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
