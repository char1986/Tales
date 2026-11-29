package com.family.tales.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.tales.BuildConfig
import com.family.tales.data.AppSettingsEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    isScanning: Boolean,
    scanMessage: String?,
    updateState: AppUpdateUiState,
    onBack: () -> Unit,
    onImportZip: () -> Unit,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onToggleRewind: (Boolean) -> Unit,
    onToggleSteeringSeek: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    Scaffold(
        containerColor = TalesColors.CreamBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TalesColors.NavyDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = { Text("家长与车机设置", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Library & Zip Import card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("离线书库与导入", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TalesColors.InkPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (settings.libraryTreeUri.isNullOrBlank()) {
                            "可直接导入 .zip 书包（自动增量合并并保留播放进度），或授权手机上的 Books 文件夹。"
                        } else {
                            "已授权目录：${settings.libraryDisplayName.ifBlank { settings.libraryTreeUri }}"
                        },
                        fontSize = 13.sp,
                        color = TalesColors.InkSecondary,
                    )
                    if (!scanMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(scanMessage, fontSize = 12.sp, color = TalesColors.SuccessGreen, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onImportZip,
                        enabled = !isScanning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TalesColors.WarmGold,
                            contentColor = TalesColors.NavyDeep,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("导入 .zip 书包", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onPickFolder,
                            enabled = !isScanning,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = TalesColors.NavyDeep)
                            Spacer(Modifier.width(6.dp))
                            Text("选择文件夹", color = TalesColors.NavyDeep)
                        }
                        OutlinedButton(
                            onClick = onRescan,
                            enabled = !isScanning,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = TalesColors.NavyDeep)
                            Spacer(Modifier.width(6.dp))
                            Text("刷新书库", color = TalesColors.NavyDeep)
                        }
                    }
                }
            }

            // Playback & Tesla Steering Wheel switches
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingSwitchRow(
                        title = "暂停后再播自动回退 3 秒",
                        subtitle = "导航语音播报或临时暂停后，自动回听上一句防漏听",
                        checked = settings.rewindOnResume,
                        onCheckedChange = onToggleRewind,
                    )

                    SettingSwitchRow(
                        title = "特斯拉方向盘左右键改为 ±15s / +30s",
                        subtitle = if (settings.steeringWheelSeekMode) {
                            "当前：左拨后退 15 秒 / 右拨快进 30 秒"
                        } else {
                            "当前：左拨上一章 / 右拨下一章（默认）"
                        },
                        checked = settings.steeringWheelSeekMode,
                        onCheckedChange = onToggleSteeringSeek,
                    )
                }
            }

            // GitHub Releases In-App Auto-Updater card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("应用版本与自动更新", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TalesColors.InkPrimary)
                        Text("v${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = TalesColors.InkSecondary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = updateState.statusMessage ?: "通过 GitHub Releases 检查并一键下载新版 APK",
                        fontSize = 13.sp,
                        color = TalesColors.InkSecondary,
                    )
                    val updateInfo = updateState.availableUpdate
                    if (updateInfo != null && updateInfo.releaseNotes.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = updateInfo.releaseNotes.take(240),
                            fontSize = 12.sp,
                            color = TalesColors.InkSecondary,
                            lineHeight = 18.sp,
                        )
                    }
                    if (updateState.isDownloading) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { updateState.downloadProgress },
                            color = TalesColors.WarmGold,
                            trackColor = TalesColors.DividerSoft,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (updateInfo != null) {
                        Button(
                            onClick = onDownloadUpdate,
                            enabled = !updateState.isDownloading,
                            colors = ButtonDefaults.buttonColors(containerColor = TalesColors.NavyDeep),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (updateState.isDownloading) {
                                    "正在下载 (${(updateState.downloadProgress * 100).toInt()}%)..."
                                } else {
                                    "下载并安装 ${updateInfo.latestVersion}"
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onCheckUpdate,
                            enabled = !updateState.isChecking,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (updateState.isChecking) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = TalesColors.NavyDeep,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("检查中...", color = TalesColors.NavyDeep)
                            } else {
                                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = TalesColors.NavyDeep)
                                Spacer(Modifier.width(8.dp))
                                Text("检查 GitHub Releases 更新", color = TalesColors.NavyDeep)
                            }
                        }
                    }
                }
            }

            // Mandatory Tesla Immersive Audio tip (Spec §4.3)
            Surface(
                color = TalesColors.WarmGoldSoft,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = TalesColors.NavyDeep,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "特斯拉车机听书音质提示",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = TalesColors.NavyDeep,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "在特斯拉中控屏「控制 > 音频」中关闭「沉浸式音效」，人声听书会更清晰无回音。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = TalesColors.InkSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TalesColors.InkPrimary)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.sp, color = TalesColors.InkSecondary, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = TalesColors.NavyDeep,
            ),
        )
    }
}
