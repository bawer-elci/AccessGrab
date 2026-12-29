package com.baverelci.accessgrab.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.baverelci.accessgrab.R
import com.baverelci.accessgrab.accessibility.AccessibilityHelper
import com.baverelci.accessgrab.network.SearchResultItem
import com.baverelci.accessgrab.player.InAppPlayerManager
import com.baverelci.accessgrab.ui.components.AccessGrabRadioDialog
import com.baverelci.accessgrab.ui.components.AccessibleButton
import com.baverelci.accessgrab.ui.components.ClipboardPromptCard
import com.baverelci.accessgrab.ui.components.DownloadCompletedCard
import com.baverelci.accessgrab.ui.components.DownloadErrorCard
import com.baverelci.accessgrab.ui.components.DownloadProgressCard
import com.baverelci.accessgrab.ui.components.InAppPlayerCard
import com.baverelci.accessgrab.ui.components.QualitySelectorCard
import com.baverelci.accessgrab.ui.components.SearchResultsCard
import com.baverelci.accessgrab.ui.components.UrlInputCard
import com.baverelci.accessgrab.viewmodel.MainViewModel
import com.baverelci.accessgrab.viewmodel.MusicAssistantState
import com.baverelci.accessgrab.viewmodel.UiState

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentTab by viewModel.currentTab.collectAsState()
    val isHaptic by viewModel.prefs.isHapticEnabled.collectAsState()
    val isCompletionSound by viewModel.prefs.isCompletionSoundEnabled.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val savedSearchState by viewModel.savedSearchState.collectAsState()
    val musicAssistantState by viewModel.musicAssistantState.collectAsState()
    val queueFeedback by viewModel.queueFeedbackMessage.collectAsState()
    val activeAnnouncement by viewModel.activeAnnouncement.collectAsState()
    val activeTranscript by viewModel.activeTranscript.collectAsState()
    val activeTranscriptUrl by viewModel.activeTranscriptUrl.collectAsState()
    val isFetchingSummary by viewModel.isFetchingSummary.collectAsState()
    val activeLyrics by viewModel.activeLyrics.collectAsState()

    // Akıllı Geri (Back) Tuşu Yönetimi:
    // Kullanıcı diğer sekmelerdeyse İndir sekmesine döner; detay veya indirme ekranındaysa mevcut arama listesine (ör. 8 şarkıya) geri döner!
    val canReturnToSearch = currentTab == 0 &&
        savedSearchState != null &&
        uiState !is UiState.SearchResultsReady &&
        uiState !is UiState.Downloading
    val isAssistantBusy = musicAssistantState is MusicAssistantState.Listening ||
        musicAssistantState is MusicAssistantState.Analyzing

    BackHandler(enabled = isAssistantBusy || canReturnToSearch || currentTab != 0) {
        when {
            isAssistantBusy -> {
                viewModel.cancelMusicRecognitionAssistant()
                AccessibilityHelper.announce(view, "Müzik tanıma iptal edildi.")
            }
            canReturnToSearch -> {
                val queryName = savedSearchState?.query ?: "Arama"
                val count = savedSearchState?.results?.size ?: 0
                viewModel.returnToSavedSearch()
                AccessibilityHelper.announce(view, "\"$queryName\" listesine geri dönüldü ($count sonuç).")
            }
            currentTab != 0 -> {
                viewModel.selectTab(0)
            }
        }
    }

    // Sunucudan Gelen Canlı Duyuru / Mesaj Penceresi
    if (activeAnnouncement != null) {
        val ann = activeAnnouncement!!
        AlertDialog(
            onDismissRequest = { viewModel.dismissAnnouncement() },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = ann.title.ifBlank { "AccessGrab Duyurusu" },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = ann.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                AccessibleButton(
                    text = "Kapat",
                    contentDesc = "Duyuru penceresini kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = { viewModel.dismissAnnouncement() }
                )
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    // Videonun Konuşma Metni / Altyazı Bilgi Kartı
    if (activeTranscript != null) {
        val tr = activeTranscript!!
        AlertDialog(
            onDismissRequest = { viewModel.dismissTranscript() },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Konuşma Metni & Altyazı",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${tr.title} (${tr.language})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = tr.transcript,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!activeTranscriptUrl.isNullOrBlank()) {
                        AccessibleButton(
                            text = if (isFetchingSummary) "Kısa Özet Çıkarılıyor…" else "Akıllı Kısa Özet Çıkar",
                            contentDesc = "Uzun videonun en önemli noktalarını maddeler halinde özetle",
                            icon = Icons.Default.Description,
                            containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                            contentColor = MaterialTheme.colorScheme.secondary,
                            enabled = !isFetchingSummary,
                            onClick = {
                                viewModel.fetchVideoSummary(activeTranscriptUrl!!)
                            }
                        )
                    }
                    AccessibleButton(
                        text = "Metni Panoya Kopyala",
                        contentDesc = "Konuşma metnini panoya kopyala",
                        icon = Icons.Default.ContentCopy,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            try {
                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cb?.setPrimaryClip(ClipData.newPlainText(tr.title, tr.transcript))
                                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                                AccessibilityHelper.announce(view, "Konuşma metni panoya kopyalandı.")
                            } catch (_: Exception) {}
                        }
                    )
                }
            },
            confirmButton = {
                AccessibleButton(
                    text = "Kapat",
                    contentDesc = "Konuşma metni bilgi kartını kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = { viewModel.dismissTranscript() }
                )
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    // #7 — Şarkı Sözleri (Lyrics) Bilgi Kartı
    if (activeLyrics != null) {
        val lyr = activeLyrics!!
        AlertDialog(
            onDismissRequest = { viewModel.dismissLyrics() },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lyrics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Şarkı Sözleri",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val headerText = if (lyr.artist.isNotBlank()) "${lyr.title} • ${lyr.artist}" else lyr.title
                    if (headerText.isNotBlank()) {
                        Text(
                            text = headerText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Text(
                        text = lyr.lyrics,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (lyr.found && lyr.lyrics.isNotBlank()) {
                        AccessibleButton(
                            text = "Sözleri Panoya Kopyala",
                            contentDesc = "Şarkı sözlerini panoya kopyala",
                            icon = Icons.Default.ContentCopy,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                try {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cb?.setPrimaryClip(ClipData.newPlainText(headerText, lyr.lyrics))
                                    if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                                    AccessibilityHelper.announce(view, "Şarkı sözleri panoya kopyalandı.")
                                } catch (_: Exception) {}
                            }
                        )
                    }
                }
            },
            confirmButton = {
                AccessibleButton(
                    text = "Kapat",
                    contentDesc = "Şarkı sözleri penceresini kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = { viewModel.dismissLyrics() }
                )
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    LaunchedEffect(queueFeedback) {
        queueFeedback?.let { msg ->
            AccessibilityHelper.announce(view, msg)
            viewModel.clearQueueFeedback()
        }
    }

    // Sekme değiştiğinde veya medya analizi/indirme başladığında klavyeyi otomatik kapat
    LaunchedEffect(currentTab, uiState) {
        if (currentTab != 0 || uiState is UiState.Loading || uiState is UiState.Downloading) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    // TalkBack canlı durum bildirimleri
    LaunchedEffect(uiState) {
        when (val state = uiState) {
            is UiState.Loading -> {
                AccessibilityHelper.announce(view, state.message)
            }
            is UiState.SearchResultsReady -> {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                AccessibilityHelper.announce(
                    view,
                    "\"${state.query}\" için ${state.results.size} sonuç bulundu. Bir sonuca çift dokunarak HD çalabilir, Eylemler menüsünden MP3 veya MP4 indirebilirsiniz."
                )
            }
            is UiState.MediaReady -> {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                val msg = "${state.data.platform} medyası hazır: ${state.data.title}. Pencerede HD izleyebilir veya MP4/MP3 olarak indirebilirsiniz."
                AccessibilityHelper.announce(view, msg)
            }
            is UiState.Downloading -> {
                if (state.progress == 0 || state.progress == 50) {
                    AccessibilityHelper.announce(view, "%${state.progress} indirildi")
                }
            }
            is UiState.DownloadCompleted -> {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                if (isCompletionSound) AccessibilityHelper.playDownloadCompleteSound(context)
                val suffix = if (savedSearchState != null) " Arama listeniz ekranda hazır duruyor." else ""
                AccessibilityHelper.announce(view, "İndirme tamamlandı: ${state.title}.$suffix")
            }
            is UiState.DownloadInitiated -> {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                AccessibilityHelper.announce(view, state.message)
            }
            is UiState.Error -> {
                if (isHaptic) AccessibilityHelper.vibrateError(context)
                if (isCompletionSound) AccessibilityHelper.playErrorAlertSound(context)
                AccessibilityHelper.announce(view, state.message)
            }
            else -> {}
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                modifier = Modifier.semantics {
                    this.contentDescription = "Ana Gezinme Çubuğu"
                }
            ) {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    icon = { Icon(Icons.Default.Download, contentDescription = null) },
                    label = { Text("İndir") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.semantics {
                        this.contentDescription = "İndir sekmesi, ${if (currentTab == 0) "seçili" else "seçili değil"}"
                    }
                )

                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
                    label = { Text("Kütüphane") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.semantics {
                        this.contentDescription = "Kütüphane sekmesi, ${if (currentTab == 1) "seçili" else "seçili değil"}"
                    }
                )

                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { viewModel.selectTab(2) },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Ayarlar") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.semantics {
                        this.contentDescription = "Ayarlar sekmesi, ${if (currentTab == 2) "seçili" else "seçili değil"}"
                    }
                )

                NavigationBarItem(
                    selected = currentTab == 3,
                    onClick = { viewModel.selectTab(3) },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text("Hakkında") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.semantics {
                        this.contentDescription = "Hakkında sekmesi, ${if (currentTab == 3) "seçili" else "seçili değil"}"
                    }
                )
            }
        },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        when (currentTab) {
            0 -> DownloaderContent(
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            1 -> LibraryScreen(
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            2 -> SettingsScreen(
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
            3 -> AboutScreen(
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}

@Composable
fun DownloaderContent(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isHaptic by viewModel.prefs.isHapticEnabled.collectAsState()
    val urlInput by viewModel.urlInput.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val savedSearchState by viewModel.savedSearchState.collectAsState()
    val searchFocusTrigger by viewModel.searchFocusTrigger.collectAsState()
    val musicAssistantState by viewModel.musicAssistantState.collectAsState()
    val selectedFormat by viewModel.selectedFormat.collectAsState()
    val selectedQuality by viewModel.selectedQuality.collectAsState()
    val clipboardUrl by viewModel.clipboardDetectedUrl.collectAsState()
    val downloadQueue by viewModel.downloadQueue.collectAsState()
    val playerState by InAppPlayerManager.state.collectAsState()
    val historyItems by viewModel.prefs.historyItems.collectAsState()
    val isFetchingTranscript by viewModel.isFetchingTranscript.collectAsState()
    val isFetchingLyrics by viewModel.isFetchingLyrics.collectAsState()
    val isFetchingSummary by viewModel.isFetchingSummary.collectAsState()
    val radioStations by viewModel.radioStations.collectAsState()
    val radioCategory by viewModel.radioCategory.collectAsState()
    val isLoadingRadios by viewModel.isLoadingRadios.collectAsState()
    val isRecognizingRadioSong by viewModel.isRecognizingRadioSong.collectAsState()
    val favoriteRadios by viewModel.prefs.favoriteRadios.collectAsState()
    val pendingShortcut by viewModel.pendingShortcutAction.collectAsState()

    var showHistoryDialog by remember { mutableStateOf(false) }
    var showRadioDialog by remember { mutableStateOf(false) }
    var bookmarkRefreshTick by remember { mutableStateOf(0) }

    val currentMediaKey = playerState.currentFile?.name ?: ""
    val currentBookmarks = remember(currentMediaKey, bookmarkRefreshTick, playerState.isLiveRadio) {
        if (currentMediaKey.isNotBlank() && !playerState.isLiveRadio) {
            viewModel.prefs.getBookmarksForMedia(currentMediaKey)
        } else {
            emptyList()
        }
    }

    fun openVideoPopupPlayer(
        title: String,
        mediaUrl: String,
        queue: List<SearchResultItem>? = null,
        author: String = ""
    ) {
        if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
        val resumedMs = InAppPlayerManager.playRemotePreview(
            title = title,
            mediaUrl = mediaUrl,
            context = context,
            prefs = viewModel.prefs,
            queue = queue,
            author = author
        )
        if (resumedMs > 4000) {
            val mins = (resumedMs / 1000) / 60
            val secs = (resumedMs / 1000) % 60
            AccessibilityHelper.announce(
                view,
                "$title kaldığınız yerden devam ediyor (${String.format("%02d:%02d", mins, secs)})."
            )
        } else {
            AccessibilityHelper.announce(view, "$title HD oynatıcıda açılıyor…")
        }
    }

    fun launchMusicAssistantWithMicCheck() {
        viewModel.startMusicRecognitionAssistant(
            context = context,
            onRecognizedPlay = { bestItem, allResults, fullQuery ->
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                AccessibilityHelper.announce(
                    view,
                    "Şarkı bulundu: $fullQuery. HD oynatıcıda açılıyor."
                )
                InAppPlayerManager.playRemotePreview(
                    title = bestItem.title,
                    mediaUrl = bestItem.url,
                    context = context,
                    prefs = viewModel.prefs,
                    forceFromStart = true,
                    queue = allResults,
                    author = bestItem.author
                )
            }
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            AccessibilityHelper.announce(view, "Mikrofon açıldı, çalan müzik dinleniyor. Lütfen telefonu müziğe yaklaştırın.")
            launchMusicAssistantWithMicCheck()
        } else {
            if (isHaptic) AccessibilityHelper.vibrateError(context)
            AccessibilityHelper.announce(view, "Çalan şarkıyı bulabilmek için mikrofon izni vermeniz gerekiyor.")
        }
    }

    fun triggerMusicAssistant() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
            AccessibilityHelper.announce(view, "Dinleniyor, lütfen telefonu çalan müziğe yaklaştırın.")
            launchMusicAssistantWithMicCheck()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(musicAssistantState) {
        when (val ms = musicAssistantState) {
            is MusicAssistantState.Analyzing -> {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                AccessibilityHelper.announce(view, "Ses kaydedildi, şarkı tanımlanıyor…")
            }
            is MusicAssistantState.Error -> {
                if (isHaptic) AccessibilityHelper.vibrateError(context)
                AccessibilityHelper.announce(view, ms.message)
            }
            else -> {}
        }
    }

    // #13 — Uygulama Simgesine Uzun Basma Kısayollarını (App Shortcuts) Karşıla
    LaunchedEffect(pendingShortcut) {
        when (pendingShortcut) {
            "FIND_SONG" -> {
                viewModel.consumeShortcutAction()
                triggerMusicAssistant()
            }
            "OPEN_RADIO" -> {
                viewModel.consumeShortcutAction()
                showRadioDialog = true
                if (radioStations.isEmpty()) viewModel.loadRadioStations("popular")
            }
            "PASTE_CLIPBOARD" -> {
                viewModel.consumeShortcutAction()
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cb?.primaryClip?.getItemAt(0)?.text?.toString()?.trim() ?: ""
                if (clip.isNotBlank()) {
                    viewModel.onUrlChanged(clip)
                    viewModel.fetchMediaInfo(clip)
                } else {
                    AccessibilityHelper.announce(view, "Panoda kopyalanmış bir bağlantı bulunamadı.")
                }
            }
        }
    }

    // #12 & #20 — AccessGrab Canlı Radyo Penceresi
    if (showRadioDialog) {
        AccessGrabRadioDialog(
            stations = radioStations,
            favoriteStations = favoriteRadios,
            selectedCategory = radioCategory,
            isLoading = isLoadingRadios,
            currentlyPlayingStreamUrl = if (playerState.isLiveRadio) playerState.rawRadioStreamUrl else null,
            onSelectCategory = { cat ->
                viewModel.loadRadioStations(cat)
            },
            onSearchStations = { q ->
                viewModel.searchRadioStations(q)
            },
            onPlayStation = { station, listContext ->
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                InAppPlayerManager.playLiveRadio(
                    station = station,
                    stationList = listContext,
                    context = context,
                    prefs = viewModel.prefs
                )
                AccessibilityHelper.announce(view, "${station.name} canlı radyo yayını başlatılıyor…")
                showRadioDialog = false
            },
            onToggleFavorite = { station ->
                val added = viewModel.prefs.toggleFavoriteRadio(station)
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                AccessibilityHelper.announce(
                    view,
                    if (added) "${station.name} favori radyolara eklendi." else "${station.name} favori radyolardan çıkarıldı."
                )
            },
            onDismiss = { showRadioDialog = false }
        )
    }

    // İzleme ve İndirme Geçmişim Diyaloğu
    if (showHistoryDialog) {
        val historyQueue = remember(historyItems) {
            historyItems.map { h ->
                SearchResultItem(
                    platform = "Geçmiş",
                    title = h.title,
                    author = h.actionType,
                    duration = 0,
                    durationFormatted = h.timestamp,
                    thumbnail = "",
                    url = h.url
                )
            }
        }
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = {
                Text(
                    text = "İzleme ve İndirme Geçmişim (${historyItems.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() }
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (historyItems.isEmpty()) {
                        Text(
                            text = "Henüz izlediğiniz veya indirdiğiniz bir medya geçmişi bulunmuyor.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        AccessibleButton(
                            text = "Geçmişi Temizle",
                            contentDesc = "Tüm izleme ve indirme geçmişini temizle",
                            icon = Icons.Default.DeleteForever,
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                            contentColor = MaterialTheme.colorScheme.error,
                            onClick = {
                                viewModel.prefs.clearWatchOrDownloadHistory()
                                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                                AccessibilityHelper.announce(view, "İzleme ve indirme geçmişi temizlendi.")
                            }
                        )

                        historyItems.forEach { entry ->
                            val savedPos = viewModel.prefs.getSavedPlaybackPosition(entry.title)
                            val resumeBadge = if (savedPos > 4000) {
                                val mins = (savedPos / 1000) / 60
                                val secs = (savedPos / 1000) % 60
                                " • Kaldığınız yer: ${String.format("%02d:%02d", mins, secs)}"
                            } else ""
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showHistoryDialog = false
                                        openVideoPopupPlayer(entry.title, entry.url, queue = historyQueue)
                                    }
                                    .semantics {
                                        this.role = Role.Button
                                        this.contentDescription = "${entry.title}. ${entry.actionType}, ${entry.timestamp}$resumeBadge. HD oynatmak için çift dokunun."
                                    }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(12.dp)
                                        .clearAndSetSemantics { }
                                ) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${entry.actionType} • ${entry.timestamp}$resumeBadge",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                AccessibleButton(
                    text = "Kapat",
                    contentDesc = "Geçmiş penceresini kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = { showHistoryDialog = false }
                )
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Başlık ve Logo Alanı
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.app_logo),
                contentDescription = "AccessGrab uygulama logosu",
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Column {
                Text(
                    text = "AccessGrab",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "HD Video & MP3 İndirici • Müzik Asistanı & Canlı Radyo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                )
            }
        }

        // Oynatıcı veya Canlı Radyo hata / durum anonsu (TalkBack sesli geri bildirimi)
        LaunchedEffect(playerState.errorAnnouncement) {
            val msg = playerState.errorAnnouncement
            if (!msg.isNullOrBlank()) {
                if (viewModel.prefs.isCompletionSoundEnabled.value && !msg.startsWith("Simultane Türkçe dublaj başladı")) {
                    AccessibilityHelper.playErrorAlertSound(context)
                }
                AccessibilityHelper.announce(view, msg)
                InAppPlayerManager.clearErrorAnnouncement()
            }
        }

        // HD Görüntülü Video & Canlı Radyo Oynatıcı Penceresi
        if (playerState.isActive && (playerState.isRemotePreview || playerState.isLiveRadio)) {
            InAppPlayerCard(
                playerState = playerState,
                onTogglePlayPause = { InAppPlayerManager.togglePlayPause() },
                onSeekBackward = {
                    InAppPlayerManager.seekBy(-10_000)
                    AccessibilityHelper.announce(view, "10 saniye geri sarıldı")
                },
                onSeekForward = {
                    InAppPlayerManager.seekBy(10_000)
                    AccessibilityHelper.announce(view, "10 saniye ileri sarıldı")
                },
                onRestartFromBeginning = {
                    InAppPlayerManager.restartFromBeginning()
                    AccessibilityHelper.announce(view, "En baştan başlatıldı")
                },
                onNext = {
                    if (InAppPlayerManager.playNext()) {
                        val nextName = InAppPlayerManager.state.value.currentFile?.name ?: ""
                        val label = if (playerState.isLiveRadio) "Sonraki radyoya geçildi" else "Sonraki videoya geçildi"
                        AccessibilityHelper.announce(view, "$label: $nextName")
                    } else {
                        AccessibilityHelper.announce(view, "Listenin sonundasınız")
                    }
                },
                onPrevious = {
                    if (InAppPlayerManager.playPrevious()) {
                        val prevName = InAppPlayerManager.state.value.currentFile?.name ?: ""
                        val label = if (playerState.isLiveRadio) "Önceki radyoya geçildi" else "Önceki videoya geçildi"
                        AccessibilityHelper.announce(view, "$label: $prevName")
                    } else {
                        AccessibilityHelper.announce(view, "Listenin başındasınız")
                    }
                },
                onCycleSpeed = {
                    val newSpeed = InAppPlayerManager.cyclePlaybackSpeed()
                    val formatted = if (newSpeed % 1.0f == 0f) "${newSpeed.toInt()}x" else "${newSpeed}x"
                    AccessibilityHelper.announce(view, "Oynatma hızı: $formatted")
                },
                onCycleVolumeBoost = {
                    val newBoost = InAppPlayerManager.cycleVolumeBoost()
                    AccessibilityHelper.announce(view, "Ses gücü: %$newBoost")
                },
                onCycleSoundProfile = {
                    val nextProf = InAppPlayerManager.cycleSoundProfile()
                    AccessibilityHelper.announce(view, "Ses profili: ${nextProf.label}")
                },
                onToggleRepeatOne = {
                    val rep = InAppPlayerManager.toggleRepeatOne()
                    AccessibilityHelper.announce(view, if (rep) "Tek parça tekrarı açıldı" else "Tek parça tekrarı kapatıldı")
                },
                onToggleShuffle = {
                    val shuf = InAppPlayerManager.toggleShuffle()
                    AccessibilityHelper.announce(view, if (shuf) "Karışık çalma açıldı" else "Karışık çalma kapatıldı")
                },
                onToggleFullscreen = {
                    val nowFs = InAppPlayerManager.toggleFullscreen()
                    AccessibilityHelper.announce(view, if (nowFs) "Tam ekrana geçildi" else "Tam ekrandan çıkıldı")
                },
                onToggleHdQuality = {
                    val nowHd = InAppPlayerManager.toggleHdQuality()
                    AccessibilityHelper.announce(
                        view,
                        if (nowHd) "HD 720p görüntü kalitesine geçiliyor" else "SD 360p veri tasarrufu kalitesine geçiliyor"
                    )
                },
                onSkipAutoNextNow = {
                    InAppPlayerManager.skipAutoNextNow()
                },
                onCancelAutoNext = {
                    InAppPlayerManager.cancelAutoNextCountdown()
                    AccessibilityHelper.announce(view, "Otomatik sonraki videoya geçiş iptal edildi")
                },
                onReadLyrics = { title ->
                    viewModel.fetchSongLyrics(title = title, url = playerState.remoteMediaUrl ?: "")
                },
                bookmarks = currentBookmarks,
                onAddBookmark = {
                    if (currentMediaKey.isNotBlank()) {
                        viewModel.prefs.addBookmarkForMedia(
                            mediaKey = currentMediaKey,
                            positionMs = playerState.currentPositionMs,
                            formattedTime = playerState.formattedPosition
                        )
                        bookmarkRefreshTick += 1
                        if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                        AccessibilityHelper.announce(view, "${playerState.formattedPosition} saniyesi işaretlendi")
                    }
                },
                onSeekToBookmark = { posMs ->
                    InAppPlayerManager.seekToMs(posMs)
                    AccessibilityHelper.announce(view, "İşaretli saniyeye atlandı")
                },
                onRemoveBookmark = { posMs ->
                    if (currentMediaKey.isNotBlank()) {
                        viewModel.prefs.removeBookmarkForMedia(currentMediaKey, posMs)
                        bookmarkRefreshTick += 1
                        AccessibilityHelper.announce(view, "İşaret silindi")
                    }
                },
                onRecognizeRadioSong = { rawRadioUrl ->
                    viewModel.recognizePlayingRadioSong(rawRadioUrl) { _, _, fullQuery ->
                        if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                        AccessibilityHelper.announce(
                            view,
                            "Radyoda çalan şarkı bulundu: $fullQuery. Aşağıdaki listeden çalabilir veya MP3 indirebilirsiniz."
                        )
                    }
                },
                isRecognizingRadioSong = isRecognizingRadioSong,
                onOpenRadioList = {
                    showRadioDialog = true
                    if (radioStations.isEmpty()) viewModel.loadRadioStations(radioCategory)
                },
                onDownloadRemoteMp4 = { title, url ->
                    InAppPlayerManager.stop()
                    viewModel.selectFormat("mp4")
                    viewModel.selectQuality("720")
                    viewModel.startTrackedDownload(
                        context = context,
                        mediaUrl = url,
                        format = "mp4",
                        title = title,
                        quality = "720"
                    )
                },
                onDownloadRemoteMp3 = { title, url ->
                    InAppPlayerManager.stop()
                    viewModel.selectFormat("mp3")
                    viewModel.selectQuality("192")
                    viewModel.startTrackedDownload(
                        context = context,
                        mediaUrl = url,
                        format = "mp3",
                        title = title,
                        quality = "192"
                    )
                },
                onStop = {
                    val wasRadio = playerState.isLiveRadio
                    InAppPlayerManager.stop()
                    AccessibilityHelper.announce(view, if (wasRadio) "Canlı radyo kapatıldı" else "Video oynatıcı penceresi kapatıldı")
                }
            )
        }

        // Panoda Algılanan Bağlantı Bildirimi
        if (clipboardUrl != null) {
            ClipboardPromptCard(
                url = clipboardUrl ?: "",
                onUseUrl = { viewModel.applyDetectedClipboardUrl() },
                onDismiss = { viewModel.dismissClipboardPrompt() }
            )
        }

        // URL Giriş ve Medyayı İncele Kartı
        UrlInputCard(
            urlInput = urlInput,
            onUrlChanged = { viewModel.onUrlChanged(it) },
            onClearInput = { viewModel.clearInput() },
            onFetchMedia = { viewModel.fetchMediaInfo() },
            onPasteAndFetch = { pasted ->
                viewModel.onUrlChanged(pasted)
                viewModel.fetchMediaInfo(pasted)
            },
            onStartMusicAssistant = { triggerMusicAssistant() },
            isLoading = uiState is UiState.Loading
        )

        // MÜZİK TANIMA ASİSTANI ("Çalan Şarkıyı Bul ve Aç")
        when (val mState = musicAssistantState) {
            is MusicAssistantState.Listening -> {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Çalan Müzik Dinleniyor (${mState.remainingSeconds} sn)…",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Lütfen telefonu müziğin duyulduğu yere yaklaştırın",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                        AccessibleButton(
                            text = "Dinlemeyi İptal Et",
                            contentDesc = "Müzik tanıma dinlemesini iptal et",
                            icon = Icons.Default.Close,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = { viewModel.cancelMusicRecognitionAssistant() }
                        )
                    }
                }
            }
            is MusicAssistantState.Analyzing -> {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            this.liveRegion = LiveRegionMode.Polite
                            this.contentDescription = "Şarkı tanımlanıyor ve hazırlanıyor, lütfen bekleyin"
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp)
                            .clearAndSetSemantics { },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "Şarkı Tanımlanıyor ve Açılıyor…",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            is MusicAssistantState.Error -> {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = mState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccessibleButton(
                                text = "Tekrar Dinle",
                                contentDesc = "Çalan şarkıyı bulmak için mikrofonla tekrar dinle",
                                icon = Icons.Default.Refresh,
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.weight(1f),
                                onClick = { triggerMusicAssistant() }
                            )
                            AccessibleButton(
                                text = "Kapat",
                                contentDesc = "Müzik asistanı uyarısını kapat",
                                icon = Icons.Default.Close,
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(0.8f),
                                onClick = { viewModel.dismissMusicAssistantError() }
                            )
                        }
                    }
                }
            }
            MusicAssistantState.Idle -> {
                AccessibleButton(
                    text = "Çalan Şarkıyı Bul (Müzik Asistanı)",
                    contentDesc = "Müzik Asistanı: Ortamda çalan müziği mikrofonla dinleyip şarkıyı bul ve doğrudan aç",
                    icon = Icons.Default.GraphicEq,
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    onClick = { triggerMusicAssistant() }
                )
            }
        }

        // #20 — AccessGrab Canlı Radyo Ana Ekran Butonu
        AccessibleButton(
            text = "AccessGrab Radyo (Canlı Radyolar)",
            contentDesc = "AccessGrab Radyo: Türkü, arabesk, pop, haber, yerel il ve dünya radyolarını canlı dinle",
            icon = Icons.Default.Radio,
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            onClick = {
                if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                showRadioDialog = true
                if (radioStations.isEmpty()) viewModel.loadRadioStations(radioCategory)
            }
        )

        // Günün Trendleri & İzleme/İndirme Geçmişim Hızlı Erişim Satırı
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccessibleButton(
                text = "Günün Trendleri",
                contentDesc = "Günün trendlerini ve en popüler müzikleri tek dokunuşla listele",
                icon = Icons.Default.TrendingUp,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (isHaptic) AccessibilityHelper.vibrateSuccess(context)
                    viewModel.loadTrendingMusic()
                }
            )

            AccessibleButton(
                text = "Geçmişim (${historyItems.size})",
                contentDesc = "İzleme ve indirme geçmişim listesini aç (${historyItems.size} kayıt)",
                icon = Icons.Default.History,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
                onClick = {
                    showHistoryDialog = true
                }
            )
        }

        // Yükleniyor Göstergesi
        if (uiState is UiState.Loading) {
            val loadingMsg = (uiState as UiState.Loading).message
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        this.liveRegion = LiveRegionMode.Polite
                        this.contentDescription = loadingMsg
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = loadingMsg,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Hata Alanı (Akıllı Yeniden Deneme Butonlu)
        if (uiState is UiState.Error) {
            val errorState = uiState as UiState.Error
            DownloadErrorCard(
                errorMessage = errorState.message,
                canRetry = errorState.canRetry,
                onRetry = { viewModel.retryLastAction(context) },
                onDismiss = { viewModel.dismissDownloadBannerKeepList() }
            )
        }

        // Canlı İlerleme Çubuğu ve İndirme Yüzdesi Göstergesi (Üstte gösterilir, alttaki arama listesi kaybolmaz!)
        if (uiState is UiState.Downloading) {
            val state = uiState as UiState.Downloading
            DownloadProgressCard(
                title = state.title,
                format = state.format,
                progress = state.progress,
                downloadedBytes = state.downloadedBytes,
                totalBytes = state.totalBytes,
                queueCount = downloadQueue.size,
                queuedTitles = downloadQueue.map { it.title },
                onCancelDownload = {
                    if (isHaptic) AccessibilityHelper.vibrateError(context)
                    viewModel.cancelActiveDownload()
                },
                onCancelAllQueue = {
                    if (isHaptic) AccessibilityHelper.vibrateError(context)
                    viewModel.clearQueueAndCancelAll()
                }
            )
        }

        // İndirme Tamamlandı Kartı (Arama listesi varsa "Tamam (Listede Kal)" sunar ve liste altta görünmeye devam eder!)
        if (uiState is UiState.DownloadCompleted) {
            val state = uiState as UiState.DownloadCompleted
            DownloadCompletedCard(
                title = state.title,
                format = state.format,
                hasActiveSearchList = savedSearchState != null,
                onOpenFile = {
                    viewModel.selectTab(1)
                },
                onDismissKeepList = {
                    viewModel.dismissDownloadBannerKeepList()
                },
                onNewMedia = {
                    viewModel.resetState()
                    viewModel.clearInput()
                }
            )
        }

        // Tekil Medya Format ve Kalite Seçimi (Eğer arama listesinden gelindiyse üstte "Arama Listesine Dön" butonu yer alır!)
        if (uiState is UiState.MediaReady) {
            val media = (uiState as UiState.MediaReady).data
            val savedList = savedSearchState
            if (savedList != null) {
                AccessibleButton(
                    text = "\"${savedList.query}\" Listesine Dön (${savedList.results.size})",
                    contentDesc = "${savedList.query} arama sonuçları listesine geri dön, toplam ${savedList.results.size} sonuç",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        viewModel.returnToSavedSearch()
                        AccessibilityHelper.announce(view, "\"${savedList.query}\" listesine dönüldü.")
                    }
                )
            }
            QualitySelectorCard(
                media = media,
                selectedFormat = selectedFormat,
                selectedQuality = selectedQuality,
                onFormatSelected = { viewModel.selectFormat(it) },
                onQualitySelected = { viewModel.selectQuality(it) },
                onStartDownload = {
                    viewModel.startTrackedDownload(
                        context = context,
                        mediaUrl = media.url,
                        format = selectedFormat,
                        title = media.title,
                        quality = selectedQuality
                    )
                },
                onQuickDownload = { fmt, qual ->
                    viewModel.selectFormat(fmt)
                    viewModel.selectQuality(qual)
                    viewModel.startTrackedDownload(
                        context = context,
                        mediaUrl = media.url,
                        format = fmt,
                        title = media.title,
                        quality = qual
                    )
                },
                onPreviewListen = {
                    openVideoPopupPlayer(
                        title = media.title,
                        mediaUrl = media.url,
                        queue = savedList?.results,
                        author = media.author
                    )
                },
                onReadTranscript = {
                    viewModel.fetchVideoTranscript(media.url)
                },
                isFetchingTranscript = isFetchingTranscript,
                onReadLyrics = {
                    viewModel.fetchSongLyrics(title = media.title, artist = media.author, url = media.url)
                },
                isFetchingLyrics = isFetchingLyrics,
                onSummarizeVideo = {
                    viewModel.fetchVideoSummary(media.url)
                },
                isFetchingSummary = isFetchingSummary
            )
        }

        // KALICI ARAMA SONUÇLARI VE OYNATMA LİSTESİ KARTI:
        // Hem doğrudan arama durumunda, hem de listeden bir şarkı indirilirken veya indirme bittiğinde
        // ekrandan ASLA kaybolmaz; kullanıcı tekrar yazmadan listedeki diğer şarkıları çalıp indirebilir!
        val visibleSearchList: UiState.SearchResultsReady? = when {
            uiState is UiState.SearchResultsReady -> uiState as UiState.SearchResultsReady
            savedSearchState != null && (
                uiState is UiState.Downloading ||
                    uiState is UiState.DownloadCompleted ||
                    uiState is UiState.Error ||
                    uiState is UiState.Idle
                ) -> savedSearchState
            else -> null
        }

        if (visibleSearchList != null) {
            SearchResultsCard(
                query = visibleSearchList.query,
                results = visibleSearchList.results,
                canLoadMore = visibleSearchList.canLoadMore,
                isLoadingMore = visibleSearchList.isLoadingMore,
                focusTriggerKey = searchFocusTrigger,
                onClearList = {
                    viewModel.clearSavedSearch()
                    AccessibilityHelper.announce(view, "Arama sonuç listesi kapatıldı.")
                },
                onSelectResultForQuality = { item ->
                    viewModel.selectSearchResultForQuality(item)
                },
                onDirectDownload = { item, fmt, qual ->
                    viewModel.selectFormat(fmt)
                    viewModel.selectQuality(qual)
                    viewModel.startTrackedDownload(
                        context = context,
                        mediaUrl = item.url,
                        format = fmt,
                        title = item.title,
                        quality = qual
                    )
                },
                onPreviewListen = { item ->
                    openVideoPopupPlayer(
                        title = item.title,
                        mediaUrl = item.url,
                        queue = visibleSearchList.results,
                        author = item.author
                    )
                },
                onDownloadAllList = { fmt, qual ->
                    viewModel.downloadAllCurrentResults(context, fmt, qual)
                },
                onReadTranscript = { item ->
                    viewModel.fetchVideoTranscript(item.url)
                },
                onReadLyrics = { item ->
                    viewModel.fetchSongLyrics(title = item.title, artist = item.author, url = item.url)
                },
                onSummarizeVideo = { item ->
                    viewModel.fetchVideoSummary(item.url)
                },
                getSavedPositionMs = { title ->
                    viewModel.prefs.getSavedPlaybackPosition(title)
                },
                onLoadMore = {
                    viewModel.loadMoreSearchResults()
                }
            )
        }

        // İndirme Başlatıldı Bildirimi (Alternatif)
        if (uiState is UiState.DownloadInitiated) {
            val state = uiState as UiState.DownloadInitiated
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        this.contentDescription = state.message
                    }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "İndirme Başlatıldı",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    AccessibleButton(
                        text = "Yeni Bir Medya İndir",
                        contentDesc = "Yeni bir bağlantı girmek için ekranı sıfırla",
                        onClick = { viewModel.resetState(); viewModel.clearInput() },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
