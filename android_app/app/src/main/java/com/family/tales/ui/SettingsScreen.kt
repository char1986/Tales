package com.family.tales.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.family.tales.data.AppSettingsEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    onBack: () -> Unit,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onToggleRewind: (Boolean) -> Unit,
    onToggleSteeringSeek: (Boolean) -> Unit,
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
            // Library directory card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("离线书库目录（Books/）", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TalesColors.InkPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (settings.libraryTreeUri.isNullOrBlank()) {
                            "尚未通过系统目录选择器授权 Books 文件夹"
                        } else {
                            "已授权：${settings.libraryDisplayName.ifBlank { settings.libraryTreeUri }}"
                        },
                        fontSize = 13.sp,
                        color = TalesColors.InkSecondary,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onPickFolder,
                            colors = ButtonDefaults.buttonColors(containerColor = TalesColors.NavyDeep),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("选择文件夹")
                        }
                        OutlinedButton(
                            onClick = onRescan,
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

            Spacer(Modifier.weight(1f))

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
