package com.baverelci.accessgrab.viewmodel

import android.app.Application
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.baverelci.accessgrab.accessibility.AccessibilityHelper
import com.baverelci.accessgrab.audio.MusicRecognizerHelper
import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.data.PreferencesManager
import com.baverelci.accessgrab.downloader.DownloadHelper
import com.baverelci.accessgrab.extractor.OnDeviceYouTubeResolver
import com.baverelci.accessgrab.network.AccessGrabApi
import com.baverelci.accessgrab.network.AnnouncementInfo
import com.baverelci.accessgrab.network.ExtractRequest
import com.baverelci.accessgrab.network.ExtractResponse
import com.baverelci.accessgrab.network.FeedbackRequest
import com.baverelci.accessgrab.network.FormatOption
import com.baverelci.accessgrab.network.LogReportRequest
import com.baverelci.accessgrab.network.LyricsRequest
import com.baverelci.accessgrab.network.LyricsResponse
import com.baverelci.accessgrab.network.RadioStationItem
import com.baverelci.accessgrab.network.RecognizeRequest
import com.baverelci.accessgrab.network.SearchRequest
import com.baverelci.accessgrab.network.SearchResultItem
import com.baverelci.accessgrab.network.TranscriptResponse
import com.baverelci.accessgrab.network.UpdateInfo
import com.baverelci.accessgrab.notification.BackgroundSyncReceiver
import com.baverelci.accessgrab.notification.DownloadNotificationHelper
import com.baverelci.accessgrab.notification.UpdateNotificationHelper
import com.baverelci.accessgrab.player.InAppPlayerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.regex.Pattern

sealed class UiState {
    object Idle : UiState()
    data class Loading(val message: String = "Medya bilgisi alınıyor…") : UiState()
    data class SearchResultsReady(
        val query: String,
        val results: List<SearchResultItem>,
        val canLoadMore: Boolean = true,
        val isLoadingMore: Boolean = false
    ) : UiState()
    data class MediaReady(val data: ExtractResponse) : UiState()
    data class Downloading(
        val title: String,
        val format: String,
        val progress: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val downloadId: Long
    ) : UiState()
    data class DownloadCompleted(
        val title: String,
        val format: String
    ) : UiState()
    data class DownloadInitiated(val message: String, val format: String) : UiState()
    data class Error(val message: String, val canRetry: Boolean = false) : UiState()
}

sealed class MusicAssistantState {
    object Idle : MusicAssistantState()
    data class Listening(val remainingSeconds: Int) : MusicAssistantState()
    object Analyzing : MusicAssistantState()
    data class Error(val message: String) : MusicAssistantState()
}

data class LastDownloadParams(
    val mediaUrl: String,
    val format: String,
    val title: String,
    val quality: String? = null
)

data class QueuedDownloadItem(
    val mediaUrl: String,
    val format: String,
    val title: String,
    val quality: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val currentVersionCode: Long = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            application.packageManager.getPackageInfo(application.packageName, 0).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            application.packageManager.getPackageInfo(application.packageName, 0).versionCode.toLong()
        }
    } catch (_: Exception) {
        1L
    }

    val currentVersionName: String = try {
        application.packageManager.getPackageInfo(application.packageName, 0).versionName ?: "3.0.0"
    } catch (_: Exception) {
        "3.0.0"
    }

    var isWaitingForInstallPermission = false

    private var lastDownloadParams: LastDownloadParams? = null
    private var activeDownloadJob: Job? = null
    private var musicAssistantJob: Job? = null
    private val pendingBatchUrls = ArrayDeque<String>()

    private val _downloadQueue = MutableStateFlow<List<QueuedDownloadItem>>(emptyList())
    val downloadQueue: StateFlow<List<QueuedDownloadItem>> = _downloadQueue.asStateFlow()

    private val _queueFeedbackMessage = MutableStateFlow<String?>(null)
    val queueFeedbackMessage: StateFlow<String?> = _queueFeedbackMessage.asStateFlow()

    fun clearQueueFeedback() {
        _queueFeedbackMessage.value = null
    }

    fun postGlobalAnnouncement(msg: String) {
        if (msg.isNotBlank()) {
            _queueFeedbackMessage.value = msg
        }
    }

    // #13 — Uygulama Simgesine Uzun Basma Kısayolları (App Shortcuts) Tetikleyicisi
    private val _pendingShortcutAction = MutableStateFlow<String?>(null)
    val pendingShortcutAction: StateFlow<String?> = _pendingShortcutAction.asStateFlow()

    fun requestShortcutAction(action: String) {
        _pendingShortcutAction.value = action
    }

    fun consumeShortcutAction() {
        _pendingShortcutAction.value = null
    }

    val prefs = PreferencesManager(application)

    private val _currentTab = MutableStateFlow(0)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    // Kalıcı Arama Sonuçları Hafızası: İndirme veya detay ekranından Geri dönüldüğünde aynı listeyi korur!
    private val _savedSearchState = MutableStateFlow<UiState.SearchResultsReady?>(null)
    val savedSearchState: StateFlow<UiState.SearchResultsReady?> = _savedSearchState.asStateFlow()

    private val _searchFocusTrigger = MutableStateFlow(0)
    val searchFocusTrigger: StateFlow<Int> = _searchFocusTrigger.asStateFlow()

    // Müzik Tanıma Asistanı ("Çalan Şarkıyı Bul") Durumu
    private val _musicAssistantState = MutableStateFlow<MusicAssistantState>(MusicAssistantState.Idle)
    val musicAssistantState: StateFlow<MusicAssistantState> = _musicAssistantState.asStateFlow()

    private val _clipboardDetectedUrl = MutableStateFlow<String?>(null)
    val clipboardDetectedUrl: StateFlow<String?> = _clipboardDetectedUrl.asStateFlow()

    // Format ve Kalite Seçimleri
    private val _selectedFormat = MutableStateFlow("mp4")
    val selectedFormat: StateFlow<String> = _selectedFormat.asStateFlow()

    private val _selectedQuality = MutableStateFlow("720")
    val selectedQuality: StateFlow<String> = _selectedQuality.asStateFlow()

    fun selectFormat(format: String) {
        _selectedFormat.value = format
        if (format.lowercase() == "mp3") {
            _selectedQuality.value = "192"
        } else {
            _selectedQuality.value = "720"
        }
    }

    fun selectQuality(quality: String) {
        _selectedQuality.value = quality
    }

    // Güncelleme Durumları
    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _updateStatusMessage = MutableStateFlow<String?>(null)
    val updateStatusMessage: StateFlow<String?> = _updateStatusMessage.asStateFlow()

    private val _isUpToDateDialogVisible = MutableStateFlow(false)
    val isUpToDateDialogVisible: StateFlow<Boolean> = _isUpToDateDialogVisible.asStateFlow()

    private val _latestChangelogText = MutableStateFlow<String?>(null)
    val latestChangelogText: StateFlow<String?> = _latestChangelogText.asStateFlow()

    private val _updateErrorMessage = MutableStateFlow<String?>(null)
    val updateErrorMessage: StateFlow<String?> = _updateErrorMessage.asStateFlow()

    // Tanılama Kayıtları (Log Gönderme) Durumları
    private val _isSendingLogs = MutableStateFlow(false)
    val isSendingLogs: StateFlow<Boolean> = _isSendingLogs.asStateFlow()

    private val _logReportStatusMessage = MutableStateFlow<String?>(null)
    val logReportStatusMessage: StateFlow<String?> = _logReportStatusMessage.asStateFlow()

    // Canlı Duyuru / Mesaj Sistemi
    private val _activeAnnouncement = MutableStateFlow<AnnouncementInfo?>(null)
    val activeAnnouncement: StateFlow<AnnouncementInfo?> = _activeAnnouncement.asStateFlow()

    // Geliştiriciye Öneri / Mesaj Gönderme
    private val _isSendingFeedback = MutableStateFlow(false)
    val isSendingFeedback: StateFlow<Boolean> = _isSendingFeedback.asStateFlow()

    private val _feedbackStatusMessage = MutableStateFlow<String?>(null)
    val feedbackStatusMessage: StateFlow<String?> = _feedbackStatusMessage.asStateFlow()

    // Videonun Altyazısını / Konuşma Metnini ve #15 Akıllı Kısa Özetini Okuma Bilgi Kartı
    private val _activeTranscript = MutableStateFlow<TranscriptResponse?>(null)
    val activeTranscript: StateFlow<TranscriptResponse?> = _activeTranscript.asStateFlow()

    private val _activeTranscriptUrl = MutableStateFlow<String?>(null)
    val activeTranscriptUrl: StateFlow<String?> = _activeTranscriptUrl.asStateFlow()

    private val _isFetchingTranscript = MutableStateFlow(false)
    val isFetchingTranscript: StateFlow<Boolean> = _isFetchingTranscript.asStateFlow()

    private val _isFetchingSummary = MutableStateFlow(false)
    val isFetchingSummary: StateFlow<Boolean> = _isFetchingSummary.asStateFlow()

    fun dismissTranscript() {
        _activeTranscript.value = null
    }

    fun fetchVideoTranscript(mediaUrl: String) {
        if (_isFetchingTranscript.value || mediaUrl.isBlank()) return
        _isFetchingTranscript.value = true
        _activeTranscriptUrl.value = mediaUrl
        _queueFeedbackMessage.value = "Videonun konuşma metni ve altyazısı hazırlanıyor…"
        viewModelScope.launch {
            try {
                val res = AccessGrabApi.service.getTranscript(ExtractRequest(url = mediaUrl))
                _isFetchingTranscript.value = false
                _activeTranscript.value = res
            } catch (e: Exception) {
                _isFetchingTranscript.value = false
                _queueFeedbackMessage.value = "Altyazı metni alınamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    fun fetchVideoSummary(mediaUrl: String) {
        if (_isFetchingSummary.value || mediaUrl.isBlank()) return
        _isFetchingSummary.value = true
        _activeTranscriptUrl.value = mediaUrl
        _queueFeedbackMessage.value = "Videonun akıllı kısa özeti çıkarılıyor…"
        viewModelScope.launch {
            try {
                val res = AccessGrabApi.service.summarizeVideo(ExtractRequest(url = mediaUrl))
                _isFetchingSummary.value = false
                _activeTranscript.value = res
            } catch (e: Exception) {
                _isFetchingSummary.value = false
                _queueFeedbackMessage.value = "Video özeti çıkarılamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    // #7 — Şarkı Sözleri (Lyrics) Bilgi Kartı
    private val _activeLyrics = MutableStateFlow<LyricsResponse?>(null)
    val activeLyrics: StateFlow<LyricsResponse?> = _activeLyrics.asStateFlow()

    private val _isFetchingLyrics = MutableStateFlow(false)
    val isFetchingLyrics: StateFlow<Boolean> = _isFetchingLyrics.asStateFlow()

    fun dismissLyrics() {
        _activeLyrics.value = null
    }

    fun fetchSongLyrics(title: String, artist: String = "", url: String = "") {
        if (_isFetchingLyrics.value || title.isBlank()) return
        _isFetchingLyrics.value = true
        _queueFeedbackMessage.value = "\"$title\" şarkı sözleri aranıyor…"
        viewModelScope.launch {
            try {
                val res = AccessGrabApi.service.getSongLyrics(
                    LyricsRequest(title = title, artist = artist, url = url)
                )
                _isFetchingLyrics.value = false
                _activeLyrics.value = res
            } catch (e: Exception) {
                _isFetchingLyrics.value = false
                _queueFeedbackMessage.value = "Şarkı sözleri alınamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    // #12 & #20 — AccessGrab Canlı Radyo İstasyonları ve Radyoda Çalan Şarkıyı Tanıma
    private val _radioStations = MutableStateFlow<List<RadioStationItem>>(emptyList())
    val radioStations: StateFlow<List<RadioStationItem>> = _radioStations.asStateFlow()

    private val _radioCategory = MutableStateFlow("popular")
    val radioCategory: StateFlow<String> = _radioCategory.asStateFlow()

    private val _isLoadingRadios = MutableStateFlow(false)
    val isLoadingRadios: StateFlow<Boolean> = _isLoadingRadios.asStateFlow()

    private val _isRecognizingRadioSong = MutableStateFlow(false)
    val isRecognizingRadioSong: StateFlow<Boolean> = _isRecognizingRadioSong.asStateFlow()

    fun loadRadioStations(category: String = _radioCategory.value) {
        _radioCategory.value = category
        if (category == "favorites") {
            _radioStations.value = prefs.favoriteRadios.value
            return
        }
        _isLoadingRadios.value = true
        viewModelScope.launch {
            try {
                val res = AccessGrabApi.service.getRadioStations(category = category, query = "", limit = 35)
                _isLoadingRadios.value = false
                _radioStations.value = res.stations
            } catch (e: Exception) {
                _isLoadingRadios.value = false
                _queueFeedbackMessage.value = "Radyo istasyonları yüklenemedi: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    fun searchRadioStations(query: String) {
        val q = query.trim()
        if (q.isBlank()) {
            loadRadioStations(_radioCategory.value)
            return
        }
        _isLoadingRadios.value = true
        _queueFeedbackMessage.value = "\"$q\" radyo istasyonları aranıyor…"
        viewModelScope.launch {
            try {
                val res = AccessGrabApi.service.getRadioStations(category = "search", query = q, limit = 40)
                _isLoadingRadios.value = false
                _radioStations.value = res.stations
                if (prefs.isCompletionSoundEnabled.value) {
                    if (res.stations.isNotEmpty()) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    } else {
                        AccessibilityHelper.playErrorAlertSound(getApplication())
                    }
                }
                _queueFeedbackMessage.value = "\"$q\" için ${res.stations.size} radyo istasyonu bulundu."
            } catch (e: Exception) {
                _isLoadingRadios.value = false
                if (prefs.isCompletionSoundEnabled.value) {
                    AccessibilityHelper.playErrorAlertSound(getApplication())
                }
                _queueFeedbackMessage.value = "Radyo araması yapılamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    fun recognizePlayingRadioSong(
        rawStreamUrl: String,
        onRecognizedFound: (bestItem: SearchResultItem, allResults: List<SearchResultItem>, fullQuery: String) -> Unit
    ) {
        if (_isRecognizingRadioSong.value || rawStreamUrl.isBlank()) return
        _isRecognizingRadioSong.value = true
        _queueFeedbackMessage.value = "Radyoda çalan şarkı tanımlanıyor, radyo yayını kesilmeden bekleniyor…"
        viewModelScope.launch {
            try {
                val response = AccessGrabApi.service.recognizeRadioSong(ExtractRequest(url = rawStreamUrl))
                _isRecognizingRadioSong.value = false
                if (response.recognized && (response.bestMatch != null || response.results.isNotEmpty())) {
                    val best = response.bestMatch ?: response.results.first()
                    val list = if (response.results.isNotEmpty()) response.results else listOf(best)
                    val queryTitle = response.fullQuery.ifBlank { best.title }
                    _urlInput.value = queryTitle
                    val readyState = UiState.SearchResultsReady(
                        query = queryTitle,
                        results = list,
                        canLoadMore = true,
                        isLoadingMore = false
                    )
                    _savedSearchState.value = readyState
                    _uiState.value = readyState
                    _searchFocusTrigger.value += 1
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    }
                    AppLogger.log("RADIO_RECOGNIZE_OK", "Radyo şarkısı tanındı: $queryTitle")
                    onRecognizedFound(best, list, queryTitle)
                } else {
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playErrorAlertSound(getApplication())
                    }
                    _queueFeedbackMessage.value = response.message?.takeIf { it.isNotBlank() }
                        ?: "Radyoda şu an tanımlanabilir bir şarkı bulunamadı (spiker konuşması veya reklam olabilir)."
                }
            } catch (e: Exception) {
                _isRecognizingRadioSong.value = false
                if (prefs.isCompletionSoundEnabled.value) {
                    AccessibilityHelper.playErrorAlertSound(getApplication())
                }
                _queueFeedbackMessage.value = "Radyo şarkısı tanımlanamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    fun clearFeedbackStatus() {
        _feedbackStatusMessage.value = null
    }

    init {
        AppLogger.init(application, currentVersionName)
        observeBackgroundNotifications()
        checkForUpdates(isManual = false)
        checkAnnouncement()
    }

    private fun observeBackgroundNotifications() {
        viewModelScope.launch {
            BackgroundSyncReceiver.latestAnnouncementFlow.collect { info ->
                if (info != null && info.active && info.id.isNotBlank() && info.message.isNotBlank()) {
                    if (info.id != prefs.getLastDismissedAnnouncementId()) {
                        _activeAnnouncement.value = info
                    }
                } else {
                    _activeAnnouncement.value = null
                }
            }
        }
        viewModelScope.launch {
            BackgroundSyncReceiver.latestUpdateFlow.collect { info ->
                if (info != null && info.latestVersionCode > currentVersionCode) {
                    _latestChangelogText.value = info.changelog
                    _updateInfo.value = info
                    _updateStatusMessage.value = "Yeni sürüm mevcut: v${info.latestVersionName}. Güncelleme özellikleri: ${info.changelog}"
                }
            }
        }
    }

    private fun startBackgroundAnnouncementPolling() {
        viewModelScope.launch {
            while (true) {
                delay(10_000L)
                try {
                    BackgroundSyncReceiver.checkServerNotifications(getApplication(), checkVersion = false)
                } catch (_: Exception) {}
            }
        }
    }

    fun checkAnnouncement() {
        viewModelScope.launch {
            try {
                BackgroundSyncReceiver.checkServerNotifications(getApplication())
                val info = BackgroundSyncReceiver.latestAnnouncementFlow.value
                if (info != null && info.active && info.id.isNotBlank() && info.message.isNotBlank()) {
                    if (info.id != prefs.getLastDismissedAnnouncementId()) {
                        _activeAnnouncement.value = info
                    }
                } else {
                    _activeAnnouncement.value = null
                }
            } catch (_: Exception) {}
        }
    }

    fun dismissAnnouncement() {
        _activeAnnouncement.value?.let { info ->
            prefs.setLastDismissedAnnouncementId(info.id)
        }
        _activeAnnouncement.value = null
    }

    /**
     * Müzik Tanıma Asistanı: Ortamda çalan müziği 6 saniye dinler, Shazam motoruyla tanır,
     * sonuç listesini kalıcı olarak kaydeder ve bulunan şarkıyı doğrudan HD oynatıcıda açar.
     */
    fun startMusicRecognitionAssistant(
        context: Context,
        onRecognizedPlay: (bestItem: SearchResultItem, allResults: List<SearchResultItem>, fullQuery: String) -> Unit
    ) {
        if (_musicAssistantState.value is MusicAssistantState.Listening ||
            _musicAssistantState.value is MusicAssistantState.Analyzing
        ) {
            return
        }

        InAppPlayerManager.pauseIfPlaying()
        musicAssistantJob?.cancel()
        musicAssistantJob = viewModelScope.launch {
            try {
                _musicAssistantState.value = MusicAssistantState.Listening(6)
                // TalkBack tıklama sesinin mikrofona girmemesi için kısa bekleme
                delay(350L)

                val recResult = MusicRecognizerHelper.recordAmbientSampleBase64(
                    context = context,
                    durationSeconds = 6,
                    onTickSecond = { rem ->
                        _musicAssistantState.value = MusicAssistantState.Listening(rem)
                    }
                )

                if (recResult.isFailure) {
                    val err = recResult.exceptionOrNull()?.localizedMessage
                        ?: "Mikrofondan ses kaydedilemedi."
                    _musicAssistantState.value = MusicAssistantState.Error(err)
                    return@launch
                }

                _musicAssistantState.value = MusicAssistantState.Analyzing
                val base64Audio = recResult.getOrThrow()
                val response = AccessGrabApi.service.recognizeMusic(
                    RecognizeRequest(audioBase64 = base64Audio, ext = "m4a")
                )

                if (response.recognized && (response.bestMatch != null || response.results.isNotEmpty())) {
                    val best = response.bestMatch ?: response.results.first()
                    val list = if (response.results.isNotEmpty()) response.results else listOf(best)
                    val queryTitle = response.fullQuery.ifBlank { best.title }

                    _urlInput.value = queryTitle
                    val readyState = UiState.SearchResultsReady(
                        query = queryTitle,
                        results = list,
                        canLoadMore = true,
                        isLoadingMore = false
                    )
                    _savedSearchState.value = readyState
                    _uiState.value = readyState
                    _musicAssistantState.value = MusicAssistantState.Idle
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    }

                    AppLogger.log("MUSIC_ASSIST_OK", "Şarkı tanındı: $queryTitle")
                    onRecognizedPlay(best, list, queryTitle)
                } else {
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playErrorAlertSound(getApplication())
                    }
                    val msg = response.message?.takeIf { it.isNotBlank() }
                        ?: "Çalan müzik tanınamadı. Lütfen telefonu müziğin kaynağına yaklaştırıp tekrar deneyin."
                    _musicAssistantState.value = MusicAssistantState.Error(msg)
                }
            } catch (_: CancellationException) {
                MusicRecognizerHelper.cancelActiveRecording()
                _musicAssistantState.value = MusicAssistantState.Idle
            } catch (e: Exception) {
                MusicRecognizerHelper.cancelActiveRecording()
                if (prefs.isCompletionSoundEnabled.value) {
                    AccessibilityHelper.playErrorAlertSound(getApplication())
                }
                _musicAssistantState.value = MusicAssistantState.Error(
                    "Müzik tanıma servisine ulaşılamadı: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
                )
            }
        }
    }

    fun cancelMusicRecognitionAssistant() {
        MusicRecognizerHelper.cancelActiveRecording()
        musicAssistantJob?.cancel()
        musicAssistantJob = null
        _musicAssistantState.value = MusicAssistantState.Idle
    }

    fun dismissMusicAssistantError() {
        if (_musicAssistantState.value is MusicAssistantState.Error) {
            _musicAssistantState.value = MusicAssistantState.Idle
        }
    }

    fun sendUserFeedback(senderName: String, message: String, onSuccess: () -> Unit = {}) {
        val cleanMsg = message.trim()
        if (cleanMsg.length < 3) {
            _feedbackStatusMessage.value = "Lütfen en az birkaç kelimelik mesaj veya önerinizi yazın."
            return
        }
        if (_isSendingFeedback.value) return
        _isSendingFeedback.value = true
        _feedbackStatusMessage.value = "Mesajınız gönderiliyor…"

        viewModelScope.launch {
            try {
                val req = FeedbackRequest(
                    senderName = senderName.trim().ifBlank { "Anonim Kullanıcı" },
                    message = cleanMsg,
                    deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE ?: "Unknown"})",
                    appVersion = currentVersionName
                )
                val res = AccessGrabApi.service.sendFeedback(req)
                _isSendingFeedback.value = false
                _feedbackStatusMessage.value = res.message ?: "Mesajınız ve öneriniz geliştiriciye başarıyla iletildi. Teşekkür ederiz!"
                onSuccess()
            } catch (e: Exception) {
                _isSendingFeedback.value = false
                _feedbackStatusMessage.value = "Mesaj gönderilemedi: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    fun shareApp(context: Context) {
        try {
            val shareText = buildString {
                appendLine("AccessGrab — Reklamsız, %100 erişilebilir sosyal medya video ve MP3 ses indiricisi & müzik tanıma asistanı!")
                appendLine()
                appendLine("YouTube, Instagram, TikTok, X (Twitter), Facebook, SoundCloud, Pinterest, Reddit, Threads, Dailymotion, Vimeo ve Twitch üzerinden HD video izleyebilir, çalan şarkıyı tek dokunuşla bulup açabilir ve MP4/MP3 olarak indirebilirsiniz.")
                appendLine()
                appendLine("Doğrudan APK İndirme Bağlantısı (Her zaman en güncel sürüm):")
                appendLine("https://baverelci.com.tr/AccessGrab.apk")
                append("İndirme Sayfası: https://baverelci.com.tr/accessgrab/indir")
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "AccessGrab - Sosyal Medya Video & MP3 İndiricisi")
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            val chooser = Intent.createChooser(intent, "AccessGrab Uygulamasını Arkadaşına Paylaş").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {}
    }

    fun selectTab(index: Int) {
        _currentTab.value = index
    }

    fun onUrlChanged(newUrl: String) {
        _urlInput.value = newUrl
        if (_uiState.value is UiState.Error) {
            _uiState.value = _savedSearchState.value ?: UiState.Idle
        }
    }

    fun clearInput() {
        _urlInput.value = ""
        if (_uiState.value !is UiState.SearchResultsReady && _uiState.value !is UiState.Downloading) {
            _uiState.value = _savedSearchState.value ?: UiState.Idle
        }
    }

    /**
     * Detaylı kalite seçimi veya tamamlanan indirme ekranından tek dokunuşla (veya Geri tuşuyla)
     * önceki arama sonuçları listesine (ör. 8 şarkılık listeye) geri döner!
     */
    fun returnToSavedSearch(): Boolean {
        val saved = _savedSearchState.value ?: return false
        _uiState.value = saved
        _searchFocusTrigger.value += 1
        return true
    }

    fun dismissDownloadBannerKeepList() {
        val saved = _savedSearchState.value
        if (saved != null) {
            _uiState.value = saved
            _searchFocusTrigger.value += 1
        } else {
            _uiState.value = UiState.Idle
        }
    }

    fun clearSavedSearch() {
        _savedSearchState.value = null
        if (_uiState.value is UiState.SearchResultsReady) {
            _uiState.value = UiState.Idle
        }
    }

    fun handleSharedText(sharedText: String?) {
        if (sharedText.isNullOrBlank()) return
        val extractedUrl = extractUrlFromText(sharedText)
        if (extractedUrl != null) {
            _urlInput.value = extractedUrl
            _currentTab.value = 0
            fetchMediaInfo(extractedUrl, fromExternalShare = true)
        } else {
            _uiState.value = UiState.Error("Paylaşılan metin içinde geçerli bir bağlantı bulunamadı.")
        }
    }

    fun checkClipboard(context: Context) {
        if (!prefs.isClipboardEnabled.value) return
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (clipboard.hasPrimaryClip() && (clipboard.primaryClipDescription?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true)) {
                val item = clipboard.primaryClip?.getItemAt(0)
                val text = item?.text?.toString() ?: ""
                val foundUrl = extractUrlFromText(text)
                if (foundUrl != null && isSupportedPlatform(foundUrl) && foundUrl != _urlInput.value) {
                    _clipboardDetectedUrl.value = foundUrl
                }
            }
        } catch (_: Exception) {}
    }

    fun applyDetectedClipboardUrl() {
        val url = _clipboardDetectedUrl.value ?: return
        _urlInput.value = url
        _clipboardDetectedUrl.value = null
        fetchMediaInfo(url)
    }

    fun dismissClipboardPrompt() {
        _clipboardDetectedUrl.value = null
    }

    fun fetchMediaInfo(targetUrl: String? = null, fromExternalShare: Boolean = false) {
        val rawUrl = (targetUrl ?: _urlInput.value).trim()

        if (rawUrl.isBlank()) {
            _uiState.value = UiState.Error("Lütfen aramak istediğiniz kelimeyi veya bir bağlantı adresi girin.")
            return
        }

        val allUrls = extractAllUrlsFromText(rawUrl)

        if (allUrls.isEmpty() && !rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true)) {
            searchMediaByQuery(rawUrl)
            return
        }

        val cleanUrl = allUrls.firstOrNull() ?: rawUrl

        if (cleanUrl.contains("youtube.com/playlist", ignoreCase = true) ||
            ((cleanUrl.contains("youtube.com", ignoreCase = true) || cleanUrl.contains("youtu.be", ignoreCase = true)) &&
                cleanUrl.contains("list=", ignoreCase = true) && !cleanUrl.contains("watch?v=", ignoreCase = true))
        ) {
            fetchPlaylistItems(cleanUrl)
            return
        }

        pendingBatchUrls.clear()
        if (allUrls.size > 1) {
            allUrls.drop(1).forEach { pendingBatchUrls.addLast(it) }
            _queueFeedbackMessage.value = "${allUrls.size} adet bağlantı algılandı. İlk medya inceleniyor, diğer ${allUrls.size - 1} bağlantı sıraya alınacak."
        }

        _uiState.value = UiState.Loading("Medya analiz ediliyor...")
        AppLogger.log("EXTRACT_START", "Bağlantı inceleniyor: $cleanUrl (Toplam algılanan: ${allUrls.size})")

        viewModelScope.launch {
            try {
                val response = if (OnDeviceYouTubeResolver.isYouTubeSingleVideoUrl(cleanUrl)) {
                    val onDevice = OnDeviceYouTubeResolver.resolve(cleanUrl)
                    onDevice?.toExtractResponse(cleanUrl)
                        ?: AccessGrabApi.service.extractMedia(ExtractRequest(url = cleanUrl))
                } else {
                    AccessGrabApi.service.extractMedia(ExtractRequest(url = cleanUrl))
                }
                AppLogger.log("EXTRACT_OK", "Medya bulundu: [${response.platform}] ${response.title} (${response.durationFormatted})")
                _uiState.value = UiState.MediaReady(response)

                val shareFmt = if (fromExternalShare) prefs.shareQuickFormat.value else "ask"
                val autoFormat = when {
                    shareFmt == "mp3" || shareFmt == "mp4" -> shareFmt
                    prefs.defaultFormat.value == "mp3" || prefs.defaultFormat.value == "mp4" -> prefs.defaultFormat.value
                    else -> "ask"
                }
                if (autoFormat == "mp4" || autoFormat == "mp3") {
                    val app = getApplication<Application>()
                    val qual = if (autoFormat == "mp3") "192" else "720"
                    startTrackedDownload(app, response.url, autoFormat, response.title, qual)
                }
            } catch (e: Exception) {
                android.util.Log.e("AccessGrab", "Extract error: ${e.message}", e)
                AppLogger.log("EXTRACT_ERR", "Medya analiz hatası ($cleanUrl)", e)
                val errorMsg = AccessGrabApi.extractReadableErrorMessage(
                    e,
                    "Medya bilgisi alınamadı. Bağlantıyı kontrol edip tekrar deneyin."
                )
                _uiState.value = UiState.Error(errorMsg, canRetry = true)
            }
        }
    }

    private fun fetchPlaylistItems(playlistUrl: String) {
        _uiState.value = UiState.Loading("Oynatma listesi videoları getiriliyor…")
        AppLogger.log("PLAYLIST_START", "Oynatma listesi inceleniyor: $playlistUrl")

        viewModelScope.launch {
            try {
                val response = AccessGrabApi.service.extractPlaylist(ExtractRequest(url = playlistUrl))
                if (response.results.isEmpty()) {
                    _uiState.value = UiState.Error("Oynatma listesinde açık video bulunamadı.")
                } else {
                    val ready = UiState.SearchResultsReady(
                        query = response.query,
                        results = response.results,
                        canLoadMore = false,
                        isLoadingMore = false
                    )
                    _savedSearchState.value = ready
                    _uiState.value = ready
                    _searchFocusTrigger.value += 1
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    }
                }
            } catch (e: Exception) {
                val errorMsg = AccessGrabApi.extractReadableErrorMessage(e, "Oynatma listesi alınamadı.")
                _uiState.value = UiState.Error(errorMsg, canRetry = true)
            }
        }
    }

    fun loadTrendingMusic() {
        _uiState.value = UiState.Loading("Günün Trendleri ve Popüler Müzikler getiriliyor…")
        viewModelScope.launch {
            try {
                val response = AccessGrabApi.service.searchMedia(
                    SearchRequest(query = "Türkiye popüler şarkılar yeni klipler 2026", limit = 15)
                )
                if (response.results.isEmpty()) {
                    _uiState.value = UiState.Error("Popüler müzik listesi şu an alınamadı.")
                } else {
                    val ready = UiState.SearchResultsReady(
                        query = "Günün Trendleri ve Popüler Müzikler",
                        results = response.results,
                        canLoadMore = false,
                        isLoadingMore = false
                    )
                    _savedSearchState.value = ready
                    _uiState.value = ready
                    _searchFocusTrigger.value += 1
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    }
                }
            } catch (e: Exception) {
                _uiState.value = UiState.Error("Trend listesi alınamadı: ${AccessGrabApi.extractReadableErrorMessage(e, "Bağlantı hatası")}", canRetry = true)
            }
        }
    }

    fun downloadAllCurrentResults(context: Context, format: String, quality: String) {
        val currentState = (_uiState.value as? UiState.SearchResultsReady) ?: _savedSearchState.value ?: return
        val items = currentState.results
        if (items.isEmpty()) return

        val first = items.first()
        val rest = items.drop(1).map {
            QueuedDownloadItem(
                mediaUrl = it.url,
                format = format,
                title = it.title,
                quality = quality
            )
        }
        _downloadQueue.value = _downloadQueue.value + rest
        _queueFeedbackMessage.value = "Toplam ${items.size} adet medya sıraya alındı. İlk medya indiriliyor: ${first.title}"
        startTrackedDownload(
            context = context,
            mediaUrl = first.url,
            format = format,
            title = first.title,
            quality = quality
        )
    }

    private fun searchMediaByQuery(query: String) {
        _uiState.value = UiState.Loading("\"$query\" aranıyor…")
        AppLogger.log("SEARCH_START", "Kelime araması başlatıldı: $query")

        viewModelScope.launch {
            try {
                val response = AccessGrabApi.service.searchMedia(SearchRequest(query = query, limit = 8))
                if (response.results.isEmpty()) {
                    _uiState.value = UiState.Error("\"$query\" için sonuç bulunamadı. Lütfen farklı bir kelime deneyin.")
                } else {
                    AppLogger.log("SEARCH_OK", "${response.results.size} sonuç bulundu ($query)")
                    val ready = UiState.SearchResultsReady(
                        query = query,
                        results = response.results,
                        canLoadMore = response.results.size >= 8,
                        isLoadingMore = false
                    )
                    _savedSearchState.value = ready
                    _uiState.value = ready
                    _searchFocusTrigger.value += 1
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playSearchResultSound(getApplication())
                    }
                }
            } catch (e: Exception) {
                AppLogger.log("SEARCH_ERR", "Arama hatası ($query)", e)
                val errorMsg = AccessGrabApi.extractReadableErrorMessage(e, "Arama sunucusuna bağlanılamadı.")
                _uiState.value = UiState.Error("Arama hatası: $errorMsg", canRetry = true)
            }
        }
    }

    fun loadMoreSearchResults() {
        val currentState = (_uiState.value as? UiState.SearchResultsReady) ?: _savedSearchState.value ?: return
        if (currentState.isLoadingMore || !currentState.canLoadMore) return

        val loadingMoreState = currentState.copy(isLoadingMore = true)
        _savedSearchState.value = loadingMoreState
        if (_uiState.value is UiState.SearchResultsReady) {
            _uiState.value = loadingMoreState
        }
        AppLogger.log("SEARCH_MORE", "Daha fazla sonuç getiriliyor: ${currentState.query}")

        viewModelScope.launch {
            try {
                val response = AccessGrabApi.service.searchMedia(SearchRequest(query = currentState.query, limit = 20))
                val mergedResults = if (response.results.isNotEmpty()) response.results else currentState.results
                val updated = UiState.SearchResultsReady(
                    query = currentState.query,
                    results = mergedResults,
                    canLoadMore = false,
                    isLoadingMore = false
                )
                _savedSearchState.value = updated
                if (_uiState.value is UiState.SearchResultsReady) {
                    _uiState.value = updated
                }
                if (prefs.isCompletionSoundEnabled.value) {
                    AccessibilityHelper.playSearchResultSound(getApplication())
                }
                _queueFeedbackMessage.value = "\"${currentState.query}\" için toplam ${mergedResults.size} arama sonucu listelendi."
            } catch (e: Exception) {
                AppLogger.log("SEARCH_MORE_ERR", "Daha fazla sonuç getirilemedi (${currentState.query})", e)
                val reverted = currentState.copy(isLoadingMore = false)
                _savedSearchState.value = reverted
                if (_uiState.value is UiState.SearchResultsReady) {
                    _uiState.value = reverted
                }
                _queueFeedbackMessage.value = "Daha fazla sonuç yüklenemedi."
            }
        }
    }

    fun selectSearchResultForQuality(item: SearchResultItem) {
        // Cihaz içi YouTube veya sunucu önbelleğini önceden ısıt: izleme/indirme anında açılsın.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (OnDeviceYouTubeResolver.isYouTubeSingleVideoUrl(item.url)) {
                    OnDeviceYouTubeResolver.resolve(item.url)
                } else {
                    AccessGrabApi.service.extractMedia(ExtractRequest(url = item.url))
                }
            } catch (_: Exception) {}
        }
        _uiState.value = UiState.MediaReady(
            ExtractResponse(
                success = true,
                platform = item.platform,
                title = item.title,
                author = item.author,
                duration = item.duration,
                durationFormatted = item.durationFormatted,
                thumbnail = item.thumbnail,
                url = item.url,
                supportedFormats = listOf(
                    FormatOption("mp4", "Video (MP4)", "HD Video"),
                    FormatOption("mp3", "Ses (MP3)", "Yüksek Kalite Ses")
                )
            )
        )
    }

    fun startTrackedDownload(
        context: Context,
        mediaUrl: String,
        format: String,
        title: String,
        quality: String? = null
    ) {
        val appContext = getApplication<Application>().applicationContext

        if (pendingBatchUrls.isNotEmpty()) {
            val batchUrls = pendingBatchUrls.toList()
            pendingBatchUrls.clear()
            viewModelScope.launch {
                for (extraUrl in batchUrls) {
                    try {
                        val info = AccessGrabApi.service.extractMedia(ExtractRequest(url = extraUrl))
                        val newItem = QueuedDownloadItem(
                            mediaUrl = info.url,
                            format = format,
                            title = info.title,
                            quality = quality
                        )
                        _downloadQueue.value = _downloadQueue.value + newItem
                        AppLogger.log("QUEUE_ADD", "Toplu kuyruğa eklendi: ${info.title}")
                    } catch (e: Exception) {
                        AppLogger.log("QUEUE_ERR", "Kuyruk URL çözümlenemedi: $extraUrl", e)
                    }
                }
            }
        }

        if (activeDownloadJob?.isActive == true) {
            val queuedItem = QueuedDownloadItem(mediaUrl, format, title, quality)
            _downloadQueue.value = _downloadQueue.value + queuedItem
            _queueFeedbackMessage.value = "Kuyruğa eklendi: $title. Sırada ${_downloadQueue.value.size} medya bekliyor."
            AppLogger.log("QUEUE_ADD", "Aktif indirme sırasında kuyruğa eklendi: $title")
            return
        }

        executeDownloadItem(appContext, QueuedDownloadItem(mediaUrl, format, title, quality))
    }

    private fun executeDownloadItem(appContext: Context, item: QueuedDownloadItem) {
        val mediaUrl = item.mediaUrl
        val format = item.format
        val title = item.title
        val quality = item.quality

        lastDownloadParams = LastDownloadParams(mediaUrl, format, title, quality)
        val formatLabel = if (!quality.isNullOrBlank()) "${format.uppercase()} ($quality)" else format.uppercase()

        prefs.addWatchOrDownloadHistory(title = title, url = mediaUrl, actionType = "İndirildi ($formatLabel)")

        _uiState.value = UiState.Downloading(
            title = title,
            format = formatLabel,
            progress = 0,
            downloadedBytes = 0L,
            totalBytes = 0L,
            downloadId = 0L
        )

        DownloadNotificationHelper.showProgressNotification(
            context = appContext,
            title = title,
            format = formatLabel,
            progress = 0,
            isIndeterminate = true,
            queueRemaining = _downloadQueue.value.size
        )

        AppLogger.log("DOWNLOAD_START", "İndirme başlatıldı: [$formatLabel] $title")

        activeDownloadJob = viewModelScope.launch {
            var lastNotifUpdateMs = 0L
            try {
                val result = DownloadHelper.downloadMediaDirect(
                    context = appContext,
                    mediaUrl = mediaUrl,
                    format = format,
                    title = title,
                    quality = quality,
                    onProgress = { progress, downloaded, total ->
                        _uiState.value = UiState.Downloading(
                            title = title,
                            format = formatLabel,
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            downloadId = 0L
                        )
                        val now = System.currentTimeMillis()
                        if (now - lastNotifUpdateMs >= 650L || progress == 100) {
                            lastNotifUpdateMs = now
                            DownloadNotificationHelper.showProgressNotification(
                                context = appContext,
                                title = title,
                                format = formatLabel,
                                progress = progress,
                                isIndeterminate = total <= 0L && downloaded <= 0L,
                                queueRemaining = _downloadQueue.value.size
                            )
                        }
                    }
                )

                if (result.isSuccess) {
                    val savedFile = result.getOrNull()
                    AppLogger.log("DOWNLOAD_OK", "İndirme tamamlandı: ${savedFile?.name} (${savedFile?.length()} bayt)")
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playDownloadCompleteSound(appContext)
                    }
                    DownloadNotificationHelper.showCompletedNotification(
                        context = appContext,
                        title = title,
                        format = formatLabel
                    )

                    val currentQueue = _downloadQueue.value
                    if (currentQueue.isNotEmpty()) {
                        val nextItem = currentQueue.first()
                        _downloadQueue.value = currentQueue.drop(1)
                        _queueFeedbackMessage.value = "$title tamamlandı. Sıradaki indiriliyor: ${nextItem.title}"
                        executeDownloadItem(appContext, nextItem)
                    } else {
                        _uiState.value = UiState.DownloadCompleted(
                            title = title,
                            format = formatLabel
                        )
                    }
                } else {
                    DownloadNotificationHelper.cancelProgressNotification(appContext)
                    val ex = result.exceptionOrNull()
                    AppLogger.log("DOWNLOAD_ERR", "İndirme başarısız: [$formatLabel] $title", ex)
                    val err = ex?.localizedMessage
                        ?: "İndirme işlemi tamamlanamadı. Bağlantınızı kontrol edip yeniden deneyebilirsiniz."
                    _uiState.value = UiState.Error(
                        message = err,
                        canRetry = true
                    )
                }
            } catch (_: CancellationException) {
                DownloadNotificationHelper.cancelProgressNotification(appContext)
                AppLogger.log("DOWNLOAD_CANCEL", "İndirme kullanıcı tarafından iptal edildi: $title")
            }
        }
    }

    fun cancelActiveDownload() {
        val appContext = getApplication<Application>().applicationContext
        DownloadHelper.cancelCurrentCall()
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        DownloadNotificationHelper.cancelProgressNotification(appContext)

        val currentQueue = _downloadQueue.value
        if (currentQueue.isNotEmpty()) {
            val nextItem = currentQueue.first()
            _downloadQueue.value = currentQueue.drop(1)
            _queueFeedbackMessage.value = "Mevcut indirme iptal edildi. Sıradakine geçiliyor: ${nextItem.title}"
            executeDownloadItem(appContext, nextItem)
        } else {
            _uiState.value = _savedSearchState.value ?: UiState.Idle
            _queueFeedbackMessage.value = "İndirme iptal edildi."
        }
    }

    fun clearQueueAndCancelAll() {
        val appContext = getApplication<Application>().applicationContext
        pendingBatchUrls.clear()
        _downloadQueue.value = emptyList()
        DownloadHelper.cancelCurrentCall()
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        DownloadNotificationHelper.cancelProgressNotification(appContext)
        _uiState.value = _savedSearchState.value ?: UiState.Idle
        _queueFeedbackMessage.value = "Aktif indirme ve tüm kuyruk iptal edildi."
    }

    fun retryLastAction(context: Context) {
        val params = lastDownloadParams
        if (params != null) {
            startTrackedDownload(
                context = context,
                mediaUrl = params.mediaUrl,
                format = params.format,
                title = params.title,
                quality = params.quality
            )
        } else if (_urlInput.value.isNotBlank()) {
            fetchMediaInfo(_urlInput.value)
        }
    }

    fun onDownloadTriggered(format: String, title: String) {
        _uiState.value = UiState.DownloadInitiated(
            message = "$title ($format) indirilmeye başlandı.",
            format = format
        )
    }

    fun resetState() {
        _savedSearchState.value = null
        _uiState.value = UiState.Idle
    }

    fun checkForUpdates(isManual: Boolean) {
        if (!isManual && !prefs.isAutoUpdateEnabled.value) return

        _isCheckingUpdate.value = true
        if (isManual) {
            _updateInfo.value = null
            _isUpToDateDialogVisible.value = false
            _updateStatusMessage.value = "Güncellemeler denetleniyor…"
            _updateErrorMessage.value = null
        }

        viewModelScope.launch {
            try {
                val info = AccessGrabApi.service.getLatestVersion()
                _isCheckingUpdate.value = false
                _latestChangelogText.value = info.changelog

                if (info.latestVersionCode > currentVersionCode) {
                    _updateInfo.value = info
                    _updateStatusMessage.value = "Yeni sürüm mevcut: v${info.latestVersionName}. Güncelleme özellikleri: ${info.changelog}"

                    val app = getApplication<Application>()
                    if ((isManual || prefs.isAutoUpdateEnabled.value) && prefs.getLastNotifiedVersionCode() < info.latestVersionCode) {
                        prefs.setLastNotifiedVersionCode(info.latestVersionCode)
                        UpdateNotificationHelper.showUpdateNotification(
                            context = app,
                            versionName = info.latestVersionName,
                            changelog = info.changelog,
                            versionCode = info.latestVersionCode
                        )
                    } else if (isManual && prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playCustomNotificationChime(app)
                    }
                } else {
                    _updateInfo.value = null
                    _updateStatusMessage.value = "Uygulamanız güncel: Sürüm v${currentVersionName}. Bu sürümün özellikleri: ${info.changelog}"
                    if (isManual) {
                        _isUpToDateDialogVisible.value = true
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AccessGrab", "Update check error: ${e.message}", e)
                _isCheckingUpdate.value = false
                if (isManual) {
                    if (prefs.isCompletionSoundEnabled.value) {
                        AccessibilityHelper.playErrorAlertSound(getApplication())
                    }
                    val err = "Güncelleme sunucusuna bağlanılamadı: ${e.localizedMessage ?: "Lütfen internet bağlantınızı kontrol edin."}"
                    _updateStatusMessage.value = err
                    _updateErrorMessage.value = err
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateInfo.value = null
    }

    fun dismissUpToDateDialog() {
        _isUpToDateDialogVisible.value = false
    }

    fun dismissUpdateErrorDialog() {
        _updateErrorMessage.value = null
    }

    fun sendDiagnosticLogs(userNote: String? = null) {
        if (_isSendingLogs.value) return
        _isSendingLogs.value = true
        _logReportStatusMessage.value = "Tanılama kayıtları gönderiliyor…"

        viewModelScope.launch {
            try {
                AppLogger.log("LOG_REPORT", "Kullanıcı tanılama kayıtlarını gönderiyor")
                val reportText = withContext(Dispatchers.IO) {
                    AppLogger.buildFullReport()
                }
                val request = LogReportRequest(
                    deviceManufacturer = Build.MANUFACTURER ?: "Unknown",
                    deviceModel = Build.MODEL ?: "Unknown",
                    androidVersion = Build.VERSION.RELEASE ?: "Unknown",
                    sdkInt = Build.VERSION.SDK_INT,
                    appVersion = currentVersionName,
                    logs = reportText,
                    userNote = userNote
                )
                val response = AccessGrabApi.service.reportClientLog(request)
                _isSendingLogs.value = false
                _logReportStatusMessage.value = response.message
                    ?: "Hata ve tanılama kayıtları başarıyla gönderildi (Kod: ${response.reportId ?: "OK"})."
            } catch (e: Exception) {
                _isSendingLogs.value = false
                _logReportStatusMessage.value = "Kayıtlar gönderilemedi: ${e.localizedMessage ?: "Bağlantınızı kontrol edin."}"
            }
        }
    }

    private fun extractUrlFromText(text: String): String? {
        return extractAllUrlsFromText(text).firstOrNull()
    }

    private fun extractAllUrlsFromText(text: String): List<String> {
        val urlRegex = "https?://(?:(?!https?://)[\\w\\d:#@%/;$()~_?\\+-=\\\\.&])+"
        val pattern = Pattern.compile(urlRegex, Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(text)
        val list = mutableListOf<String>()
        while (matcher.find()) {
            matcher.group(0)?.let { found ->
                if (!list.contains(found)) {
                    list.add(found)
                }
            }
        }
        return list
    }

    private fun isSupportedPlatform(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("instagram.com") ||
            u.contains("instagr.am") ||
            u.contains("tiktok.com") ||
            u.contains("youtube.com") ||
            u.contains("youtu.be") ||
            u.contains("twitter.com") ||
            u.contains("x.com") ||
            u.contains("t.co/") ||
            u.contains("fxtwitter.com") ||
            u.contains("vxtwitter.com") ||
            u.contains("facebook.com") ||
            u.contains("fb.watch") ||
            u.contains("fb.com") ||
            u.contains("soundcloud.com") ||
            u.contains("snd.sc") ||
            u.contains("pinterest.") ||
            u.contains("pin.it") ||
            u.contains("reddit.com") ||
            u.contains("redd.it") ||
            u.contains("v.redd.it") ||
            u.contains("threads.net") ||
            u.contains("threads.com") ||
            u.contains("dailymotion.com") ||
            u.contains("dai.ly") ||
            u.contains("vimeo.com") ||
            u.contains("twitch.tv") ||
            u.contains("kick.com")
    }
}
