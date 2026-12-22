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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuan.osscloudalbum.data.local.LocalMediaScanner
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateCloudFolderDialog(
    title: String = "新建云端文件夹",
    confirmLabel: String = "新建",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var folderName by remember { mutableStateOf("") }
    val presets = remember { listOf("精选", "旅行", "家人", "生活", "工作", "证件资料") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(text = title, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("文件夹名称（支持多级如 相册/旅行）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "快捷命名：",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = folderName.trim() == preset,
                            onClick = { folderName = preset },
                            label = { Text(preset, fontSize = 12.sp) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(folderName.trim()) },
                enabled = folderName.trim().isNotEmpty(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
fun MoveOrCopyFolderDialog(
    itemCount: Int,
    isMove: Boolean,
    existingFolders: List<String>,
    currentFolderHint: String? = null,
    onSelectTargetFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val glass = LocalMacGlass.current
    var creatingInlineFolder by remember { mutableStateOf(false) }

    if (creatingInlineFolder) {
        CreateCloudFolderDialog(
            title = if (isMove) "新建文件夹并移入 ($itemCount 项)" else "新建文件夹并复制到此处 ($itemCount 项)",
            confirmLabel = if (isMove) "新建并移动" else "新建并复制",
            onConfirm = { newFolder ->
                creatingInlineFolder = false
                onSelectTargetFolder(newFolder)
            },
            onDismiss = { creatingInlineFolder = false },
        )
        return
    }

    val candidateFolders = remember(existingFolders) {
        val set = LinkedHashSet<String>()
        set.add(AlbumViewModel.FAVORITES_FOLDER)
        set.add("DCIM/Camera/")
        existingFolders.forEach { if (it.isNotBlank()) set.add(it) }
        set.toList()
    }

    val verb = if (isMove) "移动" else "复制"

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "${verb} $itemCount 项到文件夹",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "OSS 云端零流量秒速${verb}，实况照片自动成对保持",
                    fontSize = 12.sp,
                    color = glass.textSecondary,
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Inline "Create New Folder" Row
                val createRowShape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(createRowShape)
                        .background(glass.accent.copy(alpha = 0.12f))
                        .border(0.8.dp, glass.accent.copy(alpha = 0.35f), createRowShape)
                        .clickable { creatingInlineFolder = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = glass.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "新建文件夹并${verb}到此处…",
                        color = glass.accent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(candidateFolders, key = { it }) { folder ->
                        val isFav = folder == AlbumViewModel.FAVORITES_FOLDER
                        val isCurrent = currentFolderHint != null && folder == currentFolderHint
                        val friendly = if (isFav) "收藏" else LocalMediaScanner.friendlyFolderLabel(folder)
                        val rawTrimmed = folder.trimEnd('/')
                        val rowShape = RoundedCornerShape(14.dp)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(
                                        alpha = if (isCurrent) 0.28f else 0.58f
                                    )
                                )
                                .border(0.75.dp, glass.divider, rowShape)
                                .clickable(enabled = !isCurrent) {
                                    onSelectTargetFolder(folder)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Star else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (isFav) Color(0xFFFFB800) else glass.accent,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isCurrent) "$friendly（当前所在目录）" else friendly,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isCurrent) glass.textTertiary else glass.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (rawTrimmed != friendly) {
                                    Text(
                                        text = rawTrimmed,
                                        fontSize = 11.sp,
                                        color = glass.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!isCurrent) {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = glass.textTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
fun RenameCloudItemDialog(
    item: CloudDisplayItem,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialStem = remember(item.fileName) {
        item.fileName.substringBeforeLast('.', item.fileName)
    }
    val ext = remember(item.fileName) {
        item.fileName.substringAfterLast('.', "")
    }
    var newStem by remember(initialStem) { mutableStateOf(initialStem) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(text = "重命名文件", fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = newStem,
                    onValueChange = { newStem = it },
                    label = { Text("新名称") },
                    suffix = if (ext.isNotEmpty()) {
                        { Text(".$ext") }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (item.isPairedLivePhoto) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "提示：配对的实况视频将自动同步改名，保持实况照片完整。",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(newStem.trim()) },
                enabled = newStem.trim().isNotEmpty(),
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
