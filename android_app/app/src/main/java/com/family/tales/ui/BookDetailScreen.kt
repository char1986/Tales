package com.family.tales.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.tales.data.BookShelfItem
import com.family.tales.data.ChapterEntity
import com.family.tales.domain.ResumeRewindPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailScreen(
    shelfItem: BookShelfItem,
    chapters: List<ChapterEntity>,
    nowPlaying: NowPlayingUiState,
    onBack: () -> Unit,
    onResumeBook: () -> Unit,
    onPlayChapter: (ChapterEntity) -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
) {
    val book = shelfItem.book
    val progress = shelfItem.progress
    val expandedIntros = remember { mutableStateMapOf<String, Boolean>() }

    val resumeChapter = progress?.let { p -> chapters.firstOrNull { it.chapterId == p.chapterId } }
    val resumeLabel = if (resumeChapter != null && progress.positionMs > 0L) {
        "继续上次收听 · 第${resumeChapter.index}回 ${ResumeRewindPolicy.formatDurationMs(progress.positionMs)}"
    } else {
        "开始收听 · 第1回"
    }

    Scaffold(
        containerColor = TalesColors.CreamBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TalesColors.NavyDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = book.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回书架")
                    }
                },
            )
        },
        bottomBar = {
            if (nowPlaying.hasActiveBook) {
                MiniPlayerBar(
                    nowPlaying = nowPlaying,
                    onClick = onOpenPlayer,
                    onTogglePlayPause = onTogglePlayPause,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BookCoverImage(
                                coverCachePath = book.coverCachePath,
                                title = book.title,
                                modifier = Modifier
                                    .size(104.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = book.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp,
                                    color = TalesColors.InkPrimary,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "原著：${book.author}",
                                    fontSize = 13.sp,
                                    color = TalesColors.InkSecondary,
                                )
                                if (book.narrator.isNotBlank()) {
                                    Text(
                                        text = "演播：${book.narrator}",
                                        fontSize = 13.sp,
                                        color = TalesColors.InkSecondary,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (book.ageRange.isNotBlank()) {
                                        InfoBadge("${book.ageRange} 岁")
                                    }
                                    InfoBadge("共 ${chapters.size} 回")
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        Button(
                            onClick = onResumeBook,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TalesColors.WarmGold,
                                contentColor = TalesColors.NavyDeep,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = resumeLabel,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "故事目录",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = TalesColors.InkPrimary,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                )
            }

            items(chapters, key = { it.chapterId }) { chapter ->
                val isPlayingThis = nowPlaying.bookId == book.bookId && nowPlaying.chapterId == chapter.chapterId
                val isExpanded = expandedIntros[chapter.chapterId] == true

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isPlayingThis) TalesColors.WarmGoldSoft else TalesColors.CardWhite,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isPlayingThis) 3.dp else 1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayChapter(chapter) },
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlayingThis) TalesColors.NavyDeep else TalesColors.CreamBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isPlayingThis && nowPlaying.isPlaying) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "播放中",
                                        tint = TalesColors.WarmGold,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else {
                                    Text(
                                        text = "${chapter.index}",
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPlayingThis) Color.White else TalesColors.NavyDeep,
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = chapter.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = TalesColors.InkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = ResumeRewindPolicy.formatDurationSec(chapter.durationSec),
                                    fontSize = 12.sp,
                                    color = TalesColors.InkSecondary,
                                )
                            }

                            if (chapter.introText.isNotBlank()) {
                                Surface(
                                    color = Color(0xFFEDE6DA),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.clickable {
                                        expandedIntros[chapter.chapterId] = !isExpanded
                                    },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "背景导读",
                                            fontSize = 12.sp,
                                            color = TalesColors.NavyDeep,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = TalesColors.NavyDeep,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(visible = isExpanded && chapter.introText.isNotBlank()) {
                            Text(
                                text = chapter.introText,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = TalesColors.InkSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF7F2EA))
                                    .padding(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBadge(text: String) {
    Surface(
        color = TalesColors.WarmGoldSoft,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            color = TalesColors.NavyDeep,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
