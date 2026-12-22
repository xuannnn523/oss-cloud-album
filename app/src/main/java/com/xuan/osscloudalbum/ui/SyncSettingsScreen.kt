package com.xuan.osscloudalbum.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xuan.osscloudalbum.BuildConfig
import com.xuan.osscloudalbum.data.db.SyncStatus
import com.xuan.osscloudalbum.data.prefs.AliyunRegions
import com.xuan.osscloudalbum.ui.theme.GlassActionButton
import com.xuan.osscloudalbum.ui.theme.GlassBarSurface
import com.xuan.osscloudalbum.ui.theme.GlassCard
import com.xuan.osscloudalbum.ui.theme.GlassDivider
import com.xuan.osscloudalbum.ui.theme.GlassPillChip
import com.xuan.osscloudalbum.ui.theme.GlassSectionLabel
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.MacIndigo
import com.xuan.osscloudalbum.ui.theme.MacOrange
import com.xuan.osscloudalbum.ui.theme.MacSettingIconBadge
import com.xuan.osscloudalbum.ui.theme.horizontalSafeCutoutPadding
import com.xuan.osscloudalbum.ui.theme.rememberAdaptiveLayoutInfo
import com.xuan.osscloudalbum.util.FormatUtils

@SuppressLint("BatteryLife")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncSettingsScreen(
    viewModel: AlbumViewModel,
    bottomDockClearance: Dp = 96.dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val density = LocalDensity.current
    var topHeaderHeightPx by remember { mutableIntStateOf(0) }

    val config by viewModel.ossConfig.collectAsState()
    val recentLogs by viewModel.recentLogs.collectAsState()
    val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()

    var isCreatingNewBucket by remember { mutableStateOf(false) }
    var isEditingOssForm by remember(config.isConfigured) { mutableStateOf(!config.isConfigured) }
    var showKeepAliveTipDialog by remember { mutableStateOf(false) }
    var showLogsExpanded by remember { mutableStateOf(false) }

    var bucketAlias by remember(config.activeProfileId, isCreatingNewBucket) {
        mutableStateOf(if (isCreatingNewBucket) "" else config.bucketAlias)
    }
    var endpoint by remember(config.activeProfileId, isCreatingNewBucket) {
        mutableStateOf(config.endpoint)
    }
    var bucketName by remember(config.activeProfileId, isCreatingNewBucket) {
        mutableStateOf(if (isCreatingNewBucket) "" else config.bucketName)
    }
    var rootPrefix by remember(config.activeProfileId, isCreatingNewBucket) {
        mutableStateOf(if (isCreatingNewBucket) "" else config.rootPrefix)
    }
    var accessKeyId by remember(config.accessKeyId) { mutableStateOf(config.accessKeyId) }
    var accessKeySecret by remember(config.accessKeySecret) { mutableStateOf(config.accessKeySecret) }
    var showSecret by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var isDiscovering by remember { mutableStateOf(false) }
    var testResultOk by remember { mutableStateOf<Boolean?>(null) }
    var testResultMsg by remember { mutableStateOf<String?>(null) }

    var batteryIgnored by remember {
        mutableStateOf(FormatUtils.isIgnoringBatteryOptimizations(context))
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryIgnored = FormatUtils.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val topSettingsPad = with(density) {
        if (topHeaderHeightPx > 0) topHeaderHeightPx.toDp() + 10.dp else 104.dp
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .horizontalSafeCutoutPadding()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topSettingsPad,
                bottom = bottomDockClearance + 8.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Group 1: Storage Spaces (Buckets & OSS Credentials — clean collapsible macOS card)
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                ) {
                GlassSectionLabel(text = "存储空间")
                Spacer(modifier = Modifier.height(6.dp))
                GlassCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                    config.endpoint.removePrefix("https://").removeSuffix(".aliyuncs.com")
                                } else {
                                    "填写 Bucket 与密钥"
                                },
                                color = glass.textSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        if (config.isConfigured) {
                            GlassPillChip(
                                text = if (isEditingOssForm) "收起" else "编辑",
                                selected = isEditingOssForm,
                                onClick = {
                                    isCreatingNewBucket = false
                                    isEditingOssForm = !isEditingOssForm
                                },
                            )
                        }
                    }

                    if (config.profiles.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            config.profiles.forEach { profile ->
                                val selected = !isCreatingNewBucket && profile.id == config.activeProfileId
                                GlassPillChip(
                                    text = profile.shortTitle,
                                    selected = selected,
                                    onClick = {
                                        isCreatingNewBucket = false
                                        testResultMsg = null
                                        viewModel.switchBucket(profile.id)
                                    },
                                )
                            }
                            GlassPillChip(
                                text = "新增",
                                selected = isCreatingNewBucket,
                                leadingIcon = Icons.Default.Add,
                                onClick = {
                                    isCreatingNewBucket = true
                                    isEditingOssForm = true
                                    testResultMsg = null
                                },
                            )
                            GlassPillChip(
                                text = if (isDiscovering) "读取中…" else "自动导入",
                                selected = false,
                                leadingIcon = Icons.Default.AutoAwesome,
                                onClick = {
                                    if (!isDiscovering) {
                                        isDiscovering = true
                                        testResultMsg = null
                                        viewModel.autoDiscoverBuckets(
                                            akOverride = accessKeyId,
                                            skOverride = accessKeySecret,
                                        ) { ok, msg ->
                                            isDiscovering = false
                                            testResultOk = ok
                                            testResultMsg = msg
                                        }
                                    }
                                },
                            )
                        }
                    }

                    AnimatedVisibility(visible = isEditingOssForm || isCreatingNewBucket) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            GlassDivider()
                            Spacer(modifier = Modifier.height(12.dp))

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                AliyunRegions.presets.forEach { preset ->
                                    FilterChip(
                                        selected = endpoint.equals(preset.endpoint, ignoreCase = true),
                                        onClick = { endpoint = preset.endpoint },
                                        label = { Text(preset.label, fontSize = 11.5.sp) },
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = endpoint,
                                onValueChange = { endpoint = it },
                                label = { Text("Endpoint") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (adaptive.isCompactWidth) {
                                OutlinedTextField(
                                    value = bucketName,
                                    onValueChange = { bucketName = it },
                                    label = { Text("Bucket 名") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = bucketAlias,
                                    onValueChange = { bucketAlias = it },
                                    label = { Text("备注名（选填）") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = bucketName,
                                        onValueChange = { bucketName = it },
                                        label = { Text("Bucket 名") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1.2f),
                                    )
                                    OutlinedTextField(
                                        value = bucketAlias,
                                        onValueChange = { bucketAlias = it },
                                        label = { Text("备注名") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(0.9f),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = rootPrefix,
                                onValueChange = { rootPrefix = it },
                                label = { Text("目录前缀（留空即与手机路径一致）") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = accessKeyId,
                                onValueChange = { accessKeyId = it },
                                label = { Text("AccessKey ID") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = accessKeySecret,
                                onValueChange = { accessKeySecret = it },
                                label = { Text("AccessKey Secret") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                visualTransformation = if (showSecret) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { showSecret = !showSecret }) {
                                        Icon(
                                            imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = null,
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                GlassActionButton(
                                    text = when {
                                        isTesting -> "验证中…"
                                        isCreatingNewBucket -> "添加并切换"
                                        else -> "保存并验证"
                                    },
                                    enabled = !isTesting,
                                    onClick = {
                                        isTesting = true
                                        testResultMsg = null
                                        val targetId = if (isCreatingNewBucket) null else config.activeProfileId.ifBlank { null }
                                        viewModel.saveOssCredentialsAndTest(
                                            profileId = targetId,
                                            alias = bucketAlias,
                                            endpoint = endpoint,
                                            bucketName = bucketName,
                                            accessKeyId = accessKeyId,
                                            accessKeySecret = accessKeySecret,
                                            rootPrefix = rootPrefix,
                                        ) { ok, msg ->
                                            isTesting = false
                                            testResultOk = ok
                                            testResultMsg = msg
                                            if (ok) {
                                                isCreatingNewBucket = false
                                                isEditingOssForm = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )

                                if (isCreatingNewBucket && config.profiles.isNotEmpty()) {
                                    GlassActionButton(
                                        text = "取消",
                                        isSecondary = true,
                                        onClick = {
                                            isCreatingNewBucket = false
                                            isEditingOssForm = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    testResultMsg?.let { msg ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (testResultOk == true) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = if (testResultOk == true) glass.success else glass.danger,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = msg,
                                fontSize = 12.sp,
                                color = if (testResultOk == true) glass.success else glass.danger,
                            )
                        }
                    }
                }
                }
            }

            item {
                TrafficCard(viewModel, config, Modifier.widthIn(max = adaptive.maxContentWidth).fillMaxWidth())
            }

            // Group 2: Auto-Sync Rules (Clean macOS System Settings Group)
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                ) {
                GlassSectionLabel(text = "自动同步")
                Spacer(modifier = Modifier.height(6.dp))
                GlassCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MacSettingToggleRow(
                        icon = Icons.Default.Sync,
                        badgeColor = MacIndigo,
                        title = "后台自动备份",
                        checked = config.autoBackupEnabled,
                        onCheckedChange = { viewModel.updateSyncPolicy(autoBackupEnabled = it) },
                    )
                    GlassDivider()
                    MacSettingToggleRow(
                        title = "仅 Wi-Fi 网络",
                        checked = config.wifiOnly,
                        onCheckedChange = { viewModel.updateSyncPolicy(wifiOnly = it) },
                    )
                    GlassDivider()
                    MacSettingToggleRow(
                        title = "仅充电状态",
                        checked = config.chargingOnly,
                        onCheckedChange = { viewModel.updateSyncPolicy(chargingOnly = it) },
                    )
                    GlassDivider()
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "巡检周期",
                            color = glass.textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(1, 3, 6, 12, 24).forEach { hours ->
                                GlassPillChip(
                                    text = "${hours}h",
                                    selected = config.syncIntervalHours == hours,
                                    onClick = { viewModel.updateSyncPolicy(syncIntervalHours = hours) },
                                )
                            }
                        }
                    }
                }
                }
            }

            // Group 3: System, Battery Keep-Alive & In-App Update (Zero paragraph walls!)
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                ) {
                GlassSectionLabel(text = "系统与版本")
                Spacer(modifier = Modifier.height(6.dp))
                GlassCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // Compact Battery Keep-Alive Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!batteryIgnored) {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                } else {
                                    showKeepAliveTipDialog = true
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MacSettingIconBadge(
                            icon = Icons.Default.BatteryChargingFull,
                            tintColor = glass.success,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "后台常驻保护",
                                color = glass.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (batteryIgnored) "已豁免省电限制" else "点击开启省电豁免",
                                color = if (batteryIgnored) glass.success else glass.warning,
                                fontSize = 12.sp,
                            )
                        }
                        IconButton(
                            onClick = { showKeepAliveTipDialog = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "品牌指引",
                                tint = glass.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    GlassDivider()

                    // Compact App Version & Update Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MacSettingIconBadge(
                            icon = Icons.Default.SystemUpdate,
                            tintColor = MacOrange,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "软件更新",
                                color = glass.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                color = glass.textSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = glass.accent,
                            )
                        } else {
                            GlassPillChip(
                                text = "检查更新",
                                selected = false,
                                onClick = { viewModel.checkForAppUpdate(manualTrigger = true) },
                            )
                        }
                    }

                    GlassDivider()

                    // Collapsible Recent Transfer Logs Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLogsExpanded = !showLogsExpanded }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MacSettingIconBadge(
                            icon = Icons.Default.History,
                            tintColor = Color(0xFF64748B),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "传输记录 (${recentLogs.size})",
                            color = glass.textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (showLogsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = glass.textTertiary,
                        )
                    }
                }
                }
            }

            if (showLogsExpanded && recentLogs.isNotEmpty()) {
                item {
                    if (recentLogs.any { it.status == SyncStatus.FAILED }) {
                        Row(
                            modifier = Modifier
                                .widthIn(max = adaptive.maxContentWidth)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = "清空失败记录",
                                color = glass.danger,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable { viewModel.clearFailedLogs() },
                            )
                        }
                    }
                }

                items(recentLogs.take(40), key = { "${it.bucketName}|${it.objectKey}" }) { log ->
                    val isOk = log.status == SyncStatus.SYNCED
                    GlassCard(
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        modifier = Modifier
                            .widthIn(max = adaptive.maxContentWidth)
                            .fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isOk) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = if (isOk) glass.success else glass.danger,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = log.objectKey,
                                    color = glass.textPrimary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isOk) {
                                        "${FormatUtils.formatBytes(log.sizeBytes)} · ${FormatUtils.formatFullDateTime(log.syncedAtMillis)}"
                                    } else {
                                        log.errorMessage ?: "传输失败"
                                    },
                                    color = if (isOk) glass.textTertiary else glass.danger,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Frosted macOS Header Bar (dynamically measured height)
        GlassBarSurface(
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topHeaderHeightPx = it.height },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .horizontalSafeCutoutPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxHeaderContentWidth)
                        .fillMaxWidth()
                        .padding(horizontal = if (adaptive.isNarrowPhone) 12.dp else 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "设置",
                        color = glass.textPrimary,
                        fontSize = if (adaptive.isNarrowPhone) 18.5.sp else 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (config.hasCredentials) {
                        Spacer(modifier = Modifier.width(6.dp))
                        BucketSwitcherPill(viewModel = viewModel)
                    }
                }
            }
        }
    }

    if (showKeepAliveTipDialog) {
        val (guideTitle, guideBody) = remember(batteryIgnored) {
            FormatUtils.getBrandKeepAliveGuide(batteryIgnored)
        }
        AlertDialog(
            onDismissRequest = { showKeepAliveTipDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(guideTitle, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) },
            text = { Text(guideBody, fontSize = 13.5.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKeepAliveTipDialog = false
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    }
                ) {
                    Text("应用详情")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeepAliveTipDialog = false }) {
                    Text("知道了")
                }
            },
        )
    }
}

@Composable
private fun MacSettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    badgeColor: Color = Color.Unspecified,
) {
    val glass = LocalMacGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null && badgeColor != Color.Unspecified) {
            MacSettingIconBadge(icon = icon, tintColor = badgeColor)
            Spacer(modifier = Modifier.width(12.dp))
        }
        Text(
            text = title,
            color = glass.textPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = glass.success,
            ),
            modifier = Modifier.scale(0.88f),
        )
    }
}
