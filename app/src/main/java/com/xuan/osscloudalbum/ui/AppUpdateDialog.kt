package com.xuan.osscloudalbum.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xuan.osscloudalbum.BuildConfig
import com.xuan.osscloudalbum.data.oss.RemoteAppUpdateInfo
import com.xuan.osscloudalbum.util.FormatUtils
import java.io.File

data class AppUpdateUiState(
    val availableUpdate: RemoteAppUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadPercent: Int = 0,
    val downloadedApkFile: File? = null,
    val errorMessage: String? = null,
)

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val info = state.availableUpdate ?: return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var waitingForInstallPermission by remember { mutableStateOf(false) }
    var autoInstallAttempted by remember(state.downloadedApkFile) { mutableStateOf(false) }

    // As soon as the APK finishes downloading, immediately trigger system install (or permission prompt)
    LaunchedEffect(state.downloadedApkFile) {
        val file = state.downloadedApkFile
        if (file != null && file.exists() && !autoInstallAttempted) {
            autoInstallAttempted = true
            triggerApkInstallOrPermission(
                context = context,
                apkFile = file,
                onNeedPermission = { waitingForInstallPermission = true },
                onInstalledTriggered = { onDismiss() },
            )
        }
    }

    // Automatically resume APK installation once the user returns from enabling "Allow unknown apps"
    DisposableEffect(lifecycleOwner, state.downloadedApkFile, waitingForInstallPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                waitingForInstallPermission &&
                state.downloadedApkFile != null &&
                context.packageManager.canRequestPackageInstalls()
            ) {
                waitingForInstallPermission = false
                launchSystemApkInstaller(context, state.downloadedApkFile)
                onDismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = {
            if (!state.isDownloading) {
                onDismiss()
            }
        },
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "发现新版本 v${info.versionName}",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "当前版本：v${BuildConfig.VERSION_NAME} → 最新版本：v${info.versionName}" +
                        if (info.apkSizeBytes > 0L) "（${FormatUtils.formatBytes(info.apkSizeBytes)}）" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                val timeAndSource = buildList {
                    if (info.publishedAt.isNotBlank()) add("发布时间：${info.publishedAt}")
                    add("更新源：${info.updateSourceLabel}")
                }.joinToString(" · ")
                Text(
                    text = timeAndSource,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "更新说明：\n${info.releaseNotes}",
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (state.isDownloading) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "正在从 ${info.updateSourceLabel} 下载更新包：${state.downloadPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { state.downloadPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (waitingForInstallPermission && state.downloadedApkFile != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "更新包已下载完毕！首次应用内升级需允许「OSS云相册」安装应用，开启开关后将自动调起覆盖安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }

                state.errorMessage?.let { err ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            val readyFile = state.downloadedApkFile
            if (readyFile != null && readyFile.exists()) {
                Button(
                    onClick = {
                        if (context.packageManager.canRequestPackageInstalls()) {
                            launchSystemApkInstaller(context, readyFile)
                            onDismiss()
                        } else {
                            waitingForInstallPermission = true
                            openUnknownAppSourceSettings(context)
                        }
                    }
                ) {
                    Text(if (context.packageManager.canRequestPackageInstalls()) "立即覆盖安装" else "去授权并安装")
                }
            } else {
                Button(
                    onClick = onStartDownload,
                    enabled = !state.isDownloading,
                ) {
                    Text(if (state.isDownloading) "下载中…" else "立即更新")
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("暂不更新")
                }
            }
        },
    )
}

fun triggerApkInstallOrPermission(
    context: Context,
    apkFile: File,
    onNeedPermission: () -> Unit,
    onInstalledTriggered: () -> Unit,
) {
    if (context.packageManager.canRequestPackageInstalls()) {
        launchSystemApkInstaller(context, apkFile)
        onInstalledTriggered()
    } else {
        onNeedPermission()
        openUnknownAppSourceSettings(context)
    }
}

private fun openUnknownAppSourceSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

private fun launchSystemApkInstaller(context: Context, apkFile: File) {
    val apkUri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile,
    )
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(installIntent)
}
