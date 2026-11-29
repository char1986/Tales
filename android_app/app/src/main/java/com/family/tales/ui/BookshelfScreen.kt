package com.family.tales.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.family.tales.data.BookShelfItem
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    books: List<BookShelfItem>,
    nowPlaying: NowPlayingUiState,
    isScanning: Boolean,
    scanMessage: String?,
    onImportZip: () -> Unit,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onDismissScanMessage: () -> Unit,
) {
    Scaffold(
        containerColor = TalesColors.CreamBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TalesColors.NavyDeep,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoStories,
                            contentDescription = null,
                            tint = TalesColors.WarmGold,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Tales 少年听书",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onImportZip, enabled = !isScanning) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = "导入 .zip 书包")
                    }
                    IconButton(onClick = onPickFolder, enabled = !isScanning) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "选择书库文件夹")
                    }
                    IconButton(onClick = onRescan, enabled = !isScanning) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                color = TalesColors.WarmGold,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新书库")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "设置")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!scanMessage.isNullOrBlank()) {
                Surface(
                    color = TalesColors.WarmGoldSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = scanMessage,
                            color = TalesColors.NavyDeep,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissScanMessage) {
                            Text("知道了", color = TalesColors.NavyDeep, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (books.isEmpty()) {
                EmptyLibraryOnboarding(
                    onImportZip = onImportZip,
                    onPickFolder = onPickFolder,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(books, key = { it.book.bookId }) { item ->
                        BookPosterCard(
                            item = item,
                            isCurrentBook = item.book.bookId == nowPlaying.bookId,
                            onClick = { onOpenBook(item.book.bookId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookPosterCard(
    item: BookShelfItem,
    isCurrentBook: Boolean,
    onClick: () -> Unit,
) {
    val pct = (item.progressRatio * 100f).roundToInt()
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TalesColors.CardWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isCurrentBook) 6.dp else 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TalesColors.NavyDeep),
                contentAlignment = Alignment.Center,
            ) {
                BookCoverImage(
                    coverCachePath = item.book.coverCachePath,
                    title = item.book.title,
                    modifier = Modifier.fillMaxSize(),
                )
                if (isCurrentBook) {
                    Surface(
                        color = TalesColors.WarmGold,
                        shape = RoundedCornerShape(bottomStart = 12.dp),
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        Text(
                            text = "正在听",
                            color = TalesColors.NavyDeep,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = item.book.title,
                color = TalesColors.InkPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 20.sp,
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "共 ${item.book.chapterCount} 回",
                    color = TalesColors.InkSecondary,
                    fontSize = 12.sp,
                )
                Text(
                    text = if (pct > 0) "已听 $pct%" else "未开始",
                    color = if (pct > 0) TalesColors.NavyDeep else TalesColors.InkSecondary,
                    fontWeight = if (pct > 0) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 12.sp,
                )
            }

            Spacer(Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { item.progressRatio },
                color = TalesColors.WarmGold,
                trackColor = TalesColors.DividerSoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        }
    }
}

@Composable
fun BookCoverImage(
    coverCachePath: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    val file = if (coverCachePath.isNotBlank()) File(coverCachePath) else null
    if (file != null && file.exists()) {
        AsyncImage(
            model = file,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(TalesColors.NavyDeep),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title.take(6),
                color = TalesColors.WarmGold,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Composable
private fun EmptyLibraryOnboarding(
    onImportZip: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(TalesColors.WarmGoldSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoStories,
                contentDescription = null,
                tint = TalesColors.NavyDeep,
                modifier = Modifier.size(48.dp),
            )
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = "还没有离线故事书",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TalesColors.InkPrimary,
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = "推荐直接导入下载好的 .zip 单文件书包，\n或者授权手机里的 Books 文件夹离线畅听！",
            color = TalesColors.InkSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
        )

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onImportZip,
            colors = ButtonDefaults.buttonColors(
                containerColor = TalesColors.WarmGold,
                contentColor = TalesColors.NavyDeep,
            ),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.FileDownload, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("一键导入 .zip 书包（推荐）", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(
            onClick = onPickFolder,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = TalesColors.NavyDeep)
            Spacer(Modifier.width(10.dp))
            Text("选择手机上的 Books 文件夹", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TalesColors.NavyDeep)
        }
    }
}

@Composable
fun MiniPlayerBar(
    nowPlaying: NowPlayingUiState,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
) {
    Surface(
        color = TalesColors.NavyDeep,
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column {
            val progress = if (nowPlaying.durationMs > 0L) {
                (nowPlaying.positionMs.toFloat() / nowPlaying.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress },
                color = TalesColors.WarmGold,
                trackColor = TalesColors.NavySoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCoverImage(
                    coverCachePath = nowPlaying.coverCachePath,
                    title = nowPlaying.bookTitle,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = nowPlaying.chapterTitle,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = nowPlaying.bookTitle,
                        color = Color(0xFFB8C7DC),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(TalesColors.WarmGold),
                ) {
                    Icon(
                        imageVector = if (nowPlaying.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (nowPlaying.isPlaying) "暂停" else "播放",
                        tint = TalesColors.NavyDeep,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }
    }
}
