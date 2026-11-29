package com.family.tales.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.tales.domain.PlaybackConstants
import com.family.tales.domain.ResumeRewindPolicy
import com.family.tales.domain.SleepTimerPreset
import com.family.tales.domain.SleepTimerState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    nowPlaying: NowPlayingUiState,
    sleepTimer: SleepTimerState,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBack15: () -> Unit,
    onSeekForward30: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onCycleSpeed: () -> Unit,
    onSelectSleepTimer: (SleepTimerPreset) -> Unit,
) {
    var showSleepSheet by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragRatio by remember { mutableFloatStateOf(0f) }

    val durationMs = nowPlaying.durationMs.coerceAtLeast(1L)
    val displayPosMs = if (isDraggingSlider) (dragRatio * durationMs).toLong() else nowPlaying.positionMs
    val sliderValue = if (isDraggingSlider) {
        dragRatio
    } else {
        (nowPlaying.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    Scaffold(
        containerColor = TalesColors.NavyDeep,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TalesColors.NavyDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = nowPlaying.bookTitle.ifBlank { "正在收听" },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(Modifier.height(4.dp))

            // Big square poster cover
            BookCoverImage(
                coverCachePath = nowPlaying.coverCachePath,
                title = nowPlaying.bookTitle,
                modifier = Modifier
                    .size(256.dp)
                    .clip(RoundedCornerShape(28.dp)),
            )

            // Chapter & Narrator
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = nowPlaying.chapterTitle,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = nowPlaying.narrator.ifBlank { nowPlaying.bookTitle },
                    color = Color(0xFFB8C7DC),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Progress Slider
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        isDraggingSlider = true
                        dragRatio = it
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        onSeekTo((dragRatio * durationMs).toLong())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = TalesColors.WarmGold,
                        activeTrackColor = TalesColors.WarmGold,
                        inactiveTrackColor = TalesColors.NavySoft,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = ResumeRewindPolicy.formatDurationMs(displayPosMs),
                        color = Color(0xFFD6E0EE),
                        fontSize = 13.sp,
                    )
                    Text(
                        text = ResumeRewindPolicy.formatDurationMs(nowPlaying.durationMs),
                        color = Color(0xFFD6E0EE),
                        fontSize = 13.sp,
                    )
                }
            }

            // Big kid-friendly transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPrevChapter,
                    enabled = nowPlaying.hasPreviousChapter,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一章",
                        tint = if (nowPlaying.hasPreviousChapter) Color.White else Color(0xFF5D7294),
                        modifier = Modifier.size(34.dp),
                    )
                }

                SeekCircleButton(
                    label = "-15秒",
                    icon = Icons.Rounded.Replay10,
                    onClick = onSeekBack15,
                )

                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .clip(CircleShape)
                        .background(TalesColors.WarmGold)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (nowPlaying.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (nowPlaying.isPlaying) "暂停" else "播放",
                        tint = TalesColors.NavyDeep,
                        modifier = Modifier.size(46.dp),
                    )
                }

                SeekCircleButton(
                    label = "+30秒",
                    icon = Icons.Rounded.Forward30,
                    onClick = onSeekForward30,
                )

                IconButton(
                    onClick = onNextChapter,
                    enabled = nowPlaying.hasNextChapter,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一章",
                        tint = if (nowPlaying.hasNextChapter) Color.White else Color(0xFF5D7294),
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            // Speed & Bedtime Sleep Timer bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val speedText = if (nowPlaying.playbackSpeed == 1.0f) "1.0x 原速" else "${nowPlaying.playbackSpeed}x 倍速"
                Surface(
                    color = TalesColors.NavySoft,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onCycleSpeed),
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = TalesColors.WarmGold)
                        Spacer(Modifier.width(8.dp))
                        Text(speedText, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }

                val timerLabel = when {
                    !sleepTimer.isActive -> "睡前定时"
                    sleepTimer.preset == SleepTimerPreset.END_OF_CHAPTER ->
                        if (sleepTimer.isFading) "渐弱关机中..." else "播完本章"
                    else ->
                        if (sleepTimer.isFading) {
                            "渐弱 ${ResumeRewindPolicy.formatDurationMs(sleepTimer.remainingMs)}"
                        } else {
                            "定时 ${ResumeRewindPolicy.formatDurationMs(sleepTimer.remainingMs)}"
                        }
                }
                Surface(
                    color = if (sleepTimer.isActive) TalesColors.WarmGold else TalesColors.NavySoft,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showSleepSheet = true },
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = if (sleepTimer.isActive) TalesColors.NavyDeep else TalesColors.WarmGold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = timerLabel,
                            color = if (sleepTimer.isActive) TalesColors.NavyDeep else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }

    if (showSleepSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepSheet = false },
            containerColor = TalesColors.CreamBg,
        ) {
            SleepTimerSheetContent(
                current = sleepTimer,
                onSelect = { preset ->
                    onSelectSleepTimer(preset)
                    showSleepSheet = false
                },
            )
        }
    }
}

@Composable
private fun SeekCircleButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(34.dp),
        )
        Text(
            text = label,
            color = Color(0xFFD6E0EE),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SleepTimerSheetContent(
    current: SleepTimerState,
    onSelect: (SleepTimerPreset) -> Unit,
) {
    val presets = listOf(
        SleepTimerPreset.MIN_15,
        SleepTimerPreset.MIN_30,
        SleepTimerPreset.MIN_45,
        SleepTimerPreset.END_OF_CHAPTER,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            text = "睡前定时关机",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = TalesColors.InkPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "到点前最后 15 秒会轻柔降低音量至 0 后自动暂停，不会吓醒孩子",
            fontSize = 13.sp,
            color = TalesColors.InkSecondary,
        )

        Spacer(Modifier.height(16.dp))

        // 2x2 big buttons
        for (rowPresets in presets.chunked(2)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (preset in rowPresets) {
                    val selected = current.preset == preset
                    Surface(
                        color = if (selected) TalesColors.NavyDeep else TalesColors.CardWhite,
                        shape = RoundedCornerShape(16.dp),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelect(preset) },
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) TalesColors.WarmGold else TalesColors.NavyDeep,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (current.isActive) {
            TextButton(
                onClick = { onSelect(SleepTimerPreset.OFF) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("取消当前定时", color = Color(0xFFB53B3B), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
