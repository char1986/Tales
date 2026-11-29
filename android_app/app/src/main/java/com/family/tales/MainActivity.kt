package com.family.tales

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.family.tales.domain.PlaybackConstants
import com.family.tales.ui.BookDetailScreen
import com.family.tales.ui.BookshelfScreen
import com.family.tales.ui.MainViewModel
import com.family.tales.ui.PlayerScreen
import com.family.tales.ui.SettingsScreen
import com.family.tales.ui.TalesTheme

private sealed interface TalesRoute {
    data object Bookshelf : TalesRoute
    data class BookDetail(val bookId: String) : TalesRoute
    data object Player : TalesRoute
    data object Settings : TalesRoute
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* optional notification permission for foreground playback bar */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        setContent {
            TalesTheme {
                TalesAppRoot(
                    viewModel = viewModel,
                    onPersistTreePermission = { uri -> persistSafTreePermission(uri) },
                    onLaunchIntent = { intent -> startActivity(intent) },
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun persistSafTreePermission(uri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        runCatching {
            contentResolver.takePersistableUriPermission(uri, flags)
        }
        return DocumentFile.fromTreeUri(this, uri)?.name ?: uri.lastPathSegment.orEmpty()
    }
}

@Composable
private fun TalesAppRoot(
    viewModel: MainViewModel,
    onPersistTreePermission: (Uri) -> String,
    onLaunchIntent: (Intent) -> Unit,
) {
    val books by viewModel.bookshelf.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val nowPlaying by viewModel.nowPlaying.collectAsState()
    val sleepTimer by viewModel.sleepTimer.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanMessage by viewModel.scanMessage.collectAsState()
    val updateState by viewModel.updateState.collectAsState()

    var route by remember { mutableStateOf<TalesRoute>(TalesRoute.Bookshelf) }
    var previousRoute by remember { mutableStateOf<TalesRoute>(TalesRoute.Bookshelf) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            val displayName = onPersistTreePermission(uri)
            viewModel.onSafFolderPicked(uri, displayName)
        }
    }

    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importZipBook(uri)
        }
    }

    val launchZipPicker = {
        zipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
    }

    BackHandler(enabled = route != TalesRoute.Bookshelf) {
        route = when (route) {
            TalesRoute.Player -> previousRoute
            TalesRoute.Settings, is TalesRoute.BookDetail -> TalesRoute.Bookshelf
            TalesRoute.Bookshelf -> TalesRoute.Bookshelf
        }
    }

    when (val current = route) {
        TalesRoute.Bookshelf -> {
            BookshelfScreen(
                books = books,
                nowPlaying = nowPlaying,
                isScanning = isScanning,
                scanMessage = scanMessage,
                onImportZip = launchZipPicker,
                onPickFolder = { safLauncher.launch(null) },
                onRescan = { viewModel.rescanLibrary(silent = false) },
                onOpenSettings = { route = TalesRoute.Settings },
                onOpenBook = { bookId -> route = TalesRoute.BookDetail(bookId) },
                onOpenPlayer = {
                    previousRoute = TalesRoute.Bookshelf
                    route = TalesRoute.Player
                },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onDismissScanMessage = { viewModel.dismissScanMessage() },
            )
        }

        is TalesRoute.BookDetail -> {
            val shelfItem = books.firstOrNull { it.book.bookId == current.bookId }
            if (shelfItem == null) {
                route = TalesRoute.Bookshelf
            } else {
                val chapters by viewModel.observeChapters(current.bookId).collectAsState(initial = emptyList())
                BookDetailScreen(
                    shelfItem = shelfItem,
                    chapters = chapters,
                    nowPlaying = nowPlaying,
                    onBack = { route = TalesRoute.Bookshelf },
                    onResumeBook = {
                        viewModel.playBook(shelfItem.book, startChapterId = null, resumeSavedPosition = true)
                        previousRoute = current
                        route = TalesRoute.Player
                    },
                    onPlayChapter = { chapter ->
                        val isSameChapter = shelfItem.progress?.chapterId == chapter.chapterId
                        viewModel.playBook(
                            shelfItem.book,
                            startChapterId = chapter.chapterId,
                            resumeSavedPosition = isSameChapter,
                        )
                        previousRoute = current
                        route = TalesRoute.Player
                    },
                    onOpenPlayer = {
                        previousRoute = current
                        route = TalesRoute.Player
                    },
                    onTogglePlayPause = { viewModel.togglePlayPause() },
                )
            }
        }

        TalesRoute.Player -> {
            PlayerScreen(
                nowPlaying = nowPlaying,
                sleepTimer = sleepTimer,
                onBack = { route = previousRoute },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onSeekTo = { viewModel.seekTo(it) },
                onSeekBack15 = { viewModel.seekBy(-PlaybackConstants.SEEK_BACK_MS) },
                onSeekForward30 = { viewModel.seekBy(PlaybackConstants.SEEK_FORWARD_MS) },
                onPrevChapter = { viewModel.skipToPreviousChapter() },
                onNextChapter = { viewModel.skipToNextChapter() },
                onCycleSpeed = { viewModel.cyclePlaybackSpeed() },
                onSelectSleepTimer = { viewModel.setSleepTimer(it) },
            )
        }

        TalesRoute.Settings -> {
            SettingsScreen(
                settings = settings,
                isScanning = isScanning,
                scanMessage = scanMessage,
                updateState = updateState,
                onBack = { route = TalesRoute.Bookshelf },
                onImportZip = launchZipPicker,
                onPickFolder = { safLauncher.launch(null) },
                onRescan = { viewModel.rescanLibrary(silent = false) },
                onToggleRewind = { viewModel.setRewindOnResume(it) },
                onToggleSteeringSeek = { viewModel.setSteeringWheelSeekMode(it) },
                onCheckUpdate = { viewModel.checkForAppUpdate() },
                onDownloadUpdate = {
                    viewModel.downloadAndInstallUpdate { installIntent -> onLaunchIntent(installIntent) }
                },
            )
        }
    }
}
