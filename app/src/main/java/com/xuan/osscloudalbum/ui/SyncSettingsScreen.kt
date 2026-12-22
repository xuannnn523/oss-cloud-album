package com.xuan.osscloudalbum.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.xuan.osscloudalbum.data.db.SyncedMediaEntity
import com.xuan.osscloudalbum.data.prefs.AliyunRegions
import com.xuan.osscloudalbum.data.prefs.OssConfig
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
@OptIn(ExperimentalMaterial3Api::class)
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

    var showStorageSheet by remember { mutableStateOf(false) }
    var showIntervalSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var showKeepAliveTipDialog by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Core Overview Card: Storage & Billing
            item {
                StorageAndBillingOverviewCard(
                    viewModel = viewModel,
                    config = config,
                    onOpenStorageManager = { showStorageSheet = true },
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                )
            }

            // Group 1: Sync Policy
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                ) {
                    GlassSectionLabel(text = "同步策略")
                    Spacer(modifier = Modifier.height(6.dp))
                    GlassCard(
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MacSettingToggleRow(
                            icon = Icons.Default.Sync,
                            badgeColor = MacIndigo,
                            title = "后台自动备份",
                            checked = config.autoBackupEnabled,
                            onCheckedChange = { viewModel.updateSyncPolicy(autoBackupEnabled = it) },
                        )

                        AnimatedVisibility(
                            visible = config.autoBackupEnabled,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            Column {
                                GlassDivider()
                                MacSettingToggleRow(
                                    icon = Icons.Default.Wifi,
                                    badgeColor = glass.accent,
                                    title = "仅 Wi-Fi 同步",
                                    checked = config.wifiOnly,
                                    onCheckedChange = { viewModel.updateSyncPolicy(wifiOnly = it) },
                                )
                                GlassDivider()
                                MacSettingToggleRow(
                                    icon = Icons.Default.Bolt,
                                    badgeColor = glass.success,
                                    title = "仅充电时同步",
                                    checked = config.chargingOnly,
                                    onCheckedChange = { viewModel.updateSyncPolicy(chargingOnly = it) },
                                )
                                GlassDivider()
                                MacSettingNavRow(
                                    icon = Icons.Default.Schedule,
                                    badgeColor = MacOrange,
                                    title = "巡检周期",
                                    trailingText = "每 ${config.syncIntervalHours} 小时",
                                    onClick = { showIntervalSheet = true },
                                )
                            }
                        }
                    }
                }
            }

            // Group 2: App & System
            item {
                Column(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxContentWidth)
                        .fillMaxWidth(),
                ) {
                    GlassSectionLabel(text = "应用与系统")
                    Spacer(modifier = Modifier.height(6.dp))
                    GlassCard(
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MacSettingNavRow(
                            icon = Icons.Default.BatteryChargingFull,
                            badgeColor = glass.success,
                            title = "后台常驻保护",
                            trailingText = if (batteryIgnored) "已开启" else "去开启",
                            trailingColor = if (batteryIgnored) glass.success else glass.warning,
                            onClick = {
                                if (!batteryIgnored) {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                } else {
                                    showKeepAliveTipDialog = true
                                }
                            },
                        )
                        GlassDivider()
                        MacSettingNavRow(
                            icon = Icons.Default.History,
                            badgeColor = Color(0xFF64748B),
                            title = "传输记录",
                            trailingText = "${recentLogs.size} 条",
                            onClick = { showLogsSheet = true },
                        )
                        GlassDivider()
                        MacSettingNavRow(
                            icon = Icons.Default.SystemUpdate,
                            badgeColor = MacOrange,
                            title = "软件更新",
                            trailingText = "v${BuildConfig.VERSION_NAME}",
                            isLoading = isCheckingUpdate,
                            onClick = {
                                if (!isCheckingUpdate) {
                                    viewModel.checkForAppUpdate(manualTrigger = true)
                                }
                            },
                        )
                    }
                }
            }
        }

        // Top Floating Frosted Header Bar (Clean title only)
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
                        .padding(horizontal = if (adaptive.isNarrowPhone) 14.dp else 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "设置",
                        color = glass.textPrimary,
                        fontSize = if (adaptive.isNarrowPhone) 19.sp else 20.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showStorageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStorageSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            StorageManagerSheetContent(
                viewModel = viewModel,
                config = config,
                onDismiss = { showStorageSheet = false },
            )
        }
    }

    if (showIntervalSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showIntervalSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            SyncIntervalSheetContent(
                currentHours = config.syncIntervalHours,
                onSelect = { hours ->
                    viewModel.updateSyncPolicy(syncIntervalHours = hours)
                    showIntervalSheet = false
                },
            )
        }
    }

    if (showLogsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLogsSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TransferLogsSheetContent(
                recentLogs = recentLogs,
                onClearFailed = { viewModel.clearFailedLogs() },
            )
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
                    },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageManagerSheetContent(
    viewModel: AlbumViewModel,
    config: OssConfig,
    onDismiss: () -> Unit,
) {
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()

    var showForm by remember(config.isConfigured) { mutableStateOf(!config.isConfigured) }
    var isCreatingNew by remember { mutableStateOf(false) }

    var bucketAlias by remember(config.activeProfileId, isCreatingNew, showForm) {
        mutableStateOf(if (isCreatingNew) "" else config.bucketAlias)
    }
    var endpoint by remember(config.activeProfileId, isCreatingNew, showForm) {
        mutableStateOf(config.endpoint)
    }
    var bucketName by remember(config.activeProfileId, isCreatingNew, showForm) {
        mutableStateOf(if (isCreatingNew) "" else config.bucketName)
    }
    var rootPrefix by remember(config.activeProfileId, isCreatingNew, showForm) {
        mutableStateOf(if (isCreatingNew) "" else config.rootPrefix)
    }
    var accessKeyId by remember(config.accessKeyId) { mutableStateOf(config.accessKeyId) }
    var accessKeySecret by remember(config.accessKeySecret) { mutableStateOf(config.accessKeySecret) }
    var showSecret by remember { mutableStateOf(false) }

    var isBusy by remember { mutableStateOf(false) }
    var statusOk by remember { mutableStateOf<Boolean?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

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
                text = when {
                    !showForm -> "存储空间管理 (${config.profiles.size})"
                    isCreatingNew -> "新增存储空间"
                    else -> "编辑 OSS 凭据"
                },
                color = glass.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (showForm && config.profiles.isNotEmpty()) {
                GlassPillChip(
                    text = "返回列表",
                    selected = false,
                    onClick = {
                        if (!isBusy) {
                            showForm = false
                            isCreatingNew = false
                            statusMsg = null
                        }
                    },
                )
            }
        }

        if (!showForm) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                config.profiles.forEach { profile ->
                    val isActive = profile.id == config.activeProfileId
                    val itemShape = RoundedCornerShape(16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(itemShape)
                            .background(
                                if (isActive) glass.accent.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            )
                            .border(
                                width = 0.8.dp,
                                color = if (isActive) glass.accent.copy(alpha = 0.45f) else glass.divider,
                                shape = itemShape,
                            )
                            .clickable {
                                viewModel.switchBucket(profile.id)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isActive) glass.accent else glass.textTertiary,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.displayTitle,
                                color = glass.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = profile.endpoint.removePrefix("https://").removeSuffix(".aliyuncs.com"),
                                color = glass.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                            )
                        }
                        if (isActive) {
                            IconButton(
                                onClick = {
                                    isCreatingNew = false
                                    showForm = true
                                    statusMsg = null
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "编辑",
                                    tint = glass.textSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                        if (config.profiles.size > 1) {
                            IconButton(
                                onClick = { viewModel.removeBucketProfile(profile.id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "移除",
                                    tint = glass.textTertiary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassActionButton(
                    text = "新增空间",
                    icon = Icons.Default.Add,
                    onClick = {
                        isCreatingNew = true
                        showForm = true
                        statusMsg = null
                    },
                    modifier = Modifier.weight(1f),
                )
                GlassActionButton(
                    text = if (isBusy) "读取中…" else "自动导入",
                    icon = Icons.Default.AutoAwesome,
                    isSecondary = true,
                    enabled = !isBusy,
                    onClick = {
                        isBusy = true
                        statusMsg = null
                        viewModel.autoDiscoverBuckets(
                            akOverride = accessKeyId,
                            skOverride = accessKeySecret,
                        ) { ok, msg ->
                            isBusy = false
                            statusOk = ok
                            statusMsg = msg
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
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

            OutlinedTextField(
                value = endpoint,
                onValueChange = { endpoint = it },
                label = { Text("Endpoint") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (adaptive.isCompactWidth) {
                OutlinedTextField(
                    value = bucketName,
                    onValueChange = { bucketName = it },
                    label = { Text("Bucket 名") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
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

            OutlinedTextField(
                value = rootPrefix,
                onValueChange = { rootPrefix = it },
                label = { Text("目录前缀（留空即与手机路径一致）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = accessKeyId,
                onValueChange = { accessKeyId = it },
                label = { Text("AccessKey ID") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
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

            GlassActionButton(
                text = when {
                    isBusy -> "验证中…"
                    isCreatingNew -> "添加并切换"
                    else -> "保存并验证"
                },
                enabled = !isBusy,
                onClick = {
                    isBusy = true
                    statusMsg = null
                    val targetId = if (isCreatingNew) null else config.activeProfileId.ifBlank { null }
                    viewModel.saveOssCredentialsAndTest(
                        profileId = targetId,
                        alias = bucketAlias,
                        endpoint = endpoint,
                        bucketName = bucketName,
                        accessKeyId = accessKeyId,
                        accessKeySecret = accessKeySecret,
                        rootPrefix = rootPrefix,
                    ) { ok, msg ->
                        isBusy = false
                        statusOk = ok
                        statusMsg = msg
                        if (ok) {
                            isCreatingNew = false
                            showForm = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        statusMsg?.let { msg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (statusOk == true) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = if (statusOk == true) glass.success else glass.danger,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = msg,
                    fontSize = 12.sp,
                    color = if (statusOk == true) glass.success else glass.danger,
                )
            }
        }
    }
}

@Composable
private fun SyncIntervalSheetContent(
    currentHours: Int,
    onSelect: (Int) -> Unit,
) {
    val glass = LocalMacGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "巡检周期",
            color = glass.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "选择后台自动增量扫描与备份的间隔时间",
            color = glass.textSecondary,
            fontSize = 12.5.sp,
        )
        Spacer(modifier = Modifier.height(4.dp))
        listOf(1, 3, 6, 12, 24).forEach { hours ->
            val selected = currentHours == hours
            val itemShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(itemShape)
                    .background(
                        if (selected) glass.accent.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    )
                    .clickable { onSelect(hours) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "每 $hours 小时",
                    color = if (selected) glass.accent else glass.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = glass.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferLogsSheetContent(
    recentLogs: List<SyncedMediaEntity>,
    onClearFailed: () -> Unit,
) {
    val glass = LocalMacGlass.current
    val hasFailed = recentLogs.any { it.status == SyncStatus.FAILED }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "传输记录 (${recentLogs.size})",
                color = glass.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (hasFailed) {
                TextButton(onClick = onClearFailed) {
                    Text(
                        text = "清空失败记录",
                        color = glass.danger,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (recentLogs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无传输记录",
                    color = glass.textTertiary,
                    fontSize = 14.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 6.dp),
            ) {
                items(recentLogs.take(40), key = { "${it.bucketName}|${it.objectKey}" }) { log ->
                    val isOk = log.status == SyncStatus.SYNCED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isOk) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (isOk) glass.success else glass.danger,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.objectKey,
                                color = glass.textPrimary,
                                fontSize = 13.sp,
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
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacSettingToggleRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val glass = LocalMacGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MacSettingIconBadge(icon = icon, tintColor = badgeColor)
        Spacer(modifier = Modifier.width(12.dp))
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

@Composable
private fun MacSettingNavRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    trailingText: String,
    onClick: () -> Unit,
    trailingColor: Color = LocalMacGlass.current.textSecondary,
    isLoading: Boolean = false,
) {
    val glass = LocalMacGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MacSettingIconBadge(icon = icon, tintColor = badgeColor)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            color = glass.textPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = glass.accent,
            )
        } else {
            Text(
                text = trailingText,
                color = trailingColor,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = glass.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
