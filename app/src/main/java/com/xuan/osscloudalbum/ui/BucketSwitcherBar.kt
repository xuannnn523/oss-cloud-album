package com.xuan.osscloudalbum.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuan.osscloudalbum.data.prefs.AliyunRegions
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.rememberAdaptiveLayoutInfo

@Composable
fun BucketSwitcherPill(
    viewModel: AlbumViewModel,
    modifier: Modifier = Modifier,
) {
    val config by viewModel.ossConfig.collectAsState()
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    var showManagerDialog by remember { mutableStateOf(false) }

    val label = if (config.bucketName.isBlank()) {
        "选择空间"
    } else {
        config.bucketAlias.ifBlank { config.bucketName }
    }
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = modifier
            .widthIn(max = adaptive.bucketPillMaxWidth)
            .clip(shape)
            .background(glass.pillFill)
            .border(0.75.dp, glass.borderHighlight.copy(alpha = 0.65f), shape)
            .clickable { showManagerDialog = true }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Cloud,
            contentDescription = null,
            tint = glass.accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = glass.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = "切换空间",
            tint = glass.textSecondary,
            modifier = Modifier.size(16.dp),
        )
    }

    if (showManagerDialog) {
        BucketSwitcherDialog(
            viewModel = viewModel,
            onDismiss = { showManagerDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BucketSwitcherDialog(
    viewModel: AlbumViewModel,
    onDismiss: () -> Unit,
) {
    val config by viewModel.ossConfig.collectAsState()
    val glass = LocalMacGlass.current
    var showAddForm by remember { mutableStateOf(config.profiles.isEmpty()) }

    var newBucketName by remember { mutableStateOf("") }
    var newAlias by remember { mutableStateOf("") }
    var newEndpoint by remember { mutableStateOf(config.endpoint.ifBlank { "https://oss-cn-hangzhou.aliyuncs.com" }) }
    var newPrefix by remember { mutableStateOf("") }

    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = if (showAddForm) "新增存储桶" else "存储空间 (${config.profiles.size})",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            if (showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    OutlinedTextField(
                        value = newBucketName,
                        onValueChange = { newBucketName = it },
                        label = { Text("Bucket 名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newAlias,
                        onValueChange = { newAlias = it },
                        label = { Text("备注名（选填）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AliyunRegions.presets.forEach { preset ->
                            FilterChip(
                                selected = newEndpoint.equals(preset.endpoint, ignoreCase = true),
                                onClick = { newEndpoint = preset.endpoint },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = newPrefix,
                        onValueChange = { newPrefix = it },
                        label = { Text("目录前缀（选填）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    statusMessage?.let { msg ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusOk) glass.success else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(config.profiles, key = { it.id }) { profile ->
                            val isActive = profile.id == config.activeProfileId
                            val itemShape = RoundedCornerShape(16.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(itemShape)
                                    .background(
                                        if (isActive) glass.accent.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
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
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = profile.endpoint.removePrefix("https://").removeSuffix(".aliyuncs.com"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = glass.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                                if (config.profiles.size > 1) {
                                    IconButton(
                                        onClick = { viewModel.removeBucketProfile(profile.id) },
                                        modifier = Modifier.size(30.dp),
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

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                statusMessage = null
                                showAddForm = true
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("新增")
                        }

                        if (config.hasCredentials) {
                            OutlinedButton(
                                onClick = {
                                    isBusy = true
                                    statusMessage = null
                                    viewModel.autoDiscoverBuckets { ok, msg ->
                                        isBusy = false
                                        statusOk = ok
                                        statusMessage = msg
                                    }
                                },
                                enabled = !isBusy,
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("自动导入")
                            }
                        }
                    }

                    statusMessage?.let { msg ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusOk) glass.success else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (showAddForm) {
                Button(
                    onClick = {
                        isBusy = true
                        statusMessage = null
                        viewModel.addQuickBucketProfile(
                            alias = newAlias,
                            bucketName = newBucketName,
                            endpoint = newEndpoint,
                            rootPrefix = newPrefix,
                        ) { ok, msg ->
                            isBusy = false
                            statusOk = ok
                            statusMessage = msg
                            if (ok) onDismiss()
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Text(if (isBusy) "验证中…" else "保存切换")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("完成")
                }
            }
        },
        dismissButton = {
            if (showAddForm && config.profiles.isNotEmpty()) {
                TextButton(
                    onClick = {
                        statusMessage = null
                        showAddForm = false
                    },
                    enabled = !isBusy,
                ) {
                    Text("返回")
                }
            }
        },
    )
}
