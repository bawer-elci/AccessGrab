package com.baverelci.accessgrab.player

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.data.DownloadedMediaFile
import com.baverelci.accessgrab.data.PreferencesManager
import com.baverelci.accessgrab.extractor.OnDeviceYouTubeResolver
import com.baverelci.accessgrab.network.AccessGrabApi
import com.baverelci.accessgrab.network.DubbingCue
import com.baverelci.accessgrab.network.ExtractRequest
import com.baverelci.accessgrab.network.RadioStationItem
import com.baverelci.accessgrab.network.RelatedRequest
import com.baverelci.accessgrab.network.SearchResultItem
import com.baverelci.accessgrab.notification.PlayerNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class SoundProfile(val label: String) {
    NORMAL("Normal"),
    BASS_BOOST("Güçlü Bas"),
    CLEAR_VOICE("Net Konuşma"),
    ACOUSTIC("Akustik & Konser")
}

data class PlayerState(
    val currentFile: DownloadedMediaFile? = null,
    val isRemotePreview: Boolean = false,
    val remoteMediaUrl: String? = null,
    val isLiveRadio: Boolean = false,
    val rawRadioStreamUrl: String? = null,
    val radioSubtitle: String = "",
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val currentPositionMs: Int = 0,
    val durationMs: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val volumeBoostPercent: Int = 100,
    val soundProfile: SoundProfile = SoundProfile.NORMAL,
    val isRepeatOne: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isFullscreen: Boolean = false,
    val isHdQuality: Boolean = true,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val nextTitle: String? = null,
    val queuePositionText: String = "",
    val autoNextCountdownSec: Int? = null,
    val isDubbingEnabled: Boolean = false,
    val isDubbingLoading: Boolean = false,
    val dubbingStatusText: String = "",
    val currentDubbingSubtitle: String = "",
    val errorAnnouncement: String? = null
) {
    val isActive: Boolean get() = currentFile != null
    val formattedPosition: String get() = formatTimeMs(currentPositionMs)
    val formattedDuration: String get() = if (isLiveRadio) "CANLI" else formatTimeMs(durationMs)
    val formattedSpeed: String get() = if (playbackSpeed % 1.0f == 0f) "${playbackSpeed.toInt()}x" else "${playbackSpeed}x"
    val formattedBoost: String get() = when (volumeBoostPercent) {
        150 -> "%150 Yüksek Ses"
        200 -> "%200 Maksimum Ses"
        else -> "%100 Normal Ses"
    }
    val qualityLabel: String get() = if (isHdQuality) "HD (720p)" else "SD (360p)"
}

private fun formatTimeMs(ms: Int): String {
    if (ms <= 0) return "00:00"
    val totalSec = ms / 1000
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format("%02d:%02d", mins, secs)
}

@OptIn(UnstableApi::class)
object InAppPlayerManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exoPlayer: ExoPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var bassBoostEffect: BassBoost? = null
    private var equalizerEffect: Equalizer? = null
    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var pausedByAudioFocus: Boolean = false

    private var activeSurfaceHolder: SurfaceHolder? = null
    private var progressJob: Job? = null
    private var autoNextJob: Job? = null
    private var relatedFetchJob: Job? = null
    private var streamResolveJob: Job? = null
    private var dubbingJob: Job? = null

    private var dubbingTts: TextToSpeech? = null
    @Volatile
    private var dubbingTtsReady: Boolean = false
    @Volatile
    private var isTtsCurrentlySpeaking: Boolean = false
    private var dubbingCues: List<DubbingCue> = emptyList()
    private var lastSpokenCueIndex: Int = -1
    private var lastSyncedPosMs: Int = 0

    private var playlist: List<DownloadedMediaFile> = emptyList()
    private var remoteQueue: List<SearchResultItem> = emptyList()
    private var remoteIndex: Int = 0
    private var radioQueue: List<RadioStationItem> = emptyList()
    private var radioIndex: Int = 0

    private var appContext: Context? = null
    private var prefsManager: PreferencesManager? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val availableSpeeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
    private val availableBoosts = listOf(100, 150, 200)
    private val availableProfiles = SoundProfile.entries

    private val streamHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val okHttpDataSourceFactory by lazy {
        OkHttpDataSource.Factory(streamHttpClient)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 AccessGrab/3.1")
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        scope.launch {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (_state.value.isPlaying) {
                        pausedByAudioFocus = true
                        pauseInternal()
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (pausedByAudioFocus) {
                        pausedByAudioFocus = false
                        resumeInternal()
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    pausedByAudioFocus = false
                    pauseInternal()
                }
            }
        }
    }

    fun clearErrorAnnouncement() {
        if (_state.value.errorAnnouncement != null) {
            _state.value = _state.value.copy(errorAnnouncement = null)
        }
    }

    fun attachSurfaceHolder(holder: SurfaceHolder?) {
        activeSurfaceHolder = holder
        try {
            if (!_state.value.isLiveRadio && _state.value.currentFile?.isAudio == false) {
                exoPlayer?.setVideoSurfaceHolder(holder)
            }
        } catch (_: Exception) {}
    }

    fun detachSurfaceHolder(holder: SurfaceHolder?) {
        if (activeSurfaceHolder == holder) {
            activeSurfaceHolder = null
            try {
                exoPlayer?.clearVideoSurfaceHolder(holder)
            } catch (_: Exception) {}
        }
    }

    fun setFullscreen(fullscreen: Boolean) {
        if (_state.value.isActive && !_state.value.isLiveRadio) {
            _state.value = _state.value.copy(isFullscreen = fullscreen)
        }
    }

    fun toggleFullscreen(): Boolean {
        if (_state.value.isLiveRadio) return false
        val next = !_state.value.isFullscreen
        if (_state.value.isActive) {
            _state.value = _state.value.copy(isFullscreen = next)
        }
        return next
    }

    fun toggleRepeatOne(): Boolean {
        val next = !_state.value.isRepeatOne
        _state.value = _state.value.copy(isRepeatOne = next)
        try {
            if (!_state.value.isLiveRadio) {
                exoPlayer?.repeatMode = if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            }
        } catch (_: Exception) {}
        return next
    }

    fun toggleShuffle(): Boolean {
        val next = !_state.value.isShuffleEnabled
        _state.value = _state.value.copy(isShuffleEnabled = next)
        refreshQueueFlags()
        return next
    }

    fun cycleSoundProfile(): SoundProfile {
        val cur = _state.value.soundProfile
        val idx = availableProfiles.indexOf(cur)
        val nextProfile = availableProfiles[(idx + 1) % availableProfiles.size]
        _state.value = _state.value.copy(soundProfile = nextProfile)
        exoPlayer?.let { applyAudioEffectsToSession(it.audioSessionId, _state.value.volumeBoostPercent, nextProfile) }
        return nextProfile
    }

    fun pauseIfPlaying() {
        cancelAutoNextCountdown()
        if (_state.value.isPlaying) {
            pausedByAudioFocus = false
            pauseInternal()
        }
    }

    private fun buildExoPlayer(context: Context, isLiveRadio: Boolean, isAudioContent: Boolean): ExoPlayer {
        val loadControl = if (isLiveRadio) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 2500,
                    /* maxBufferMs = */ 15000,
                    /* bufferForPlaybackMs = */ 500,
                    /* bufferForPlaybackAfterRebufferMs = */ 1000
                )
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 8000,
                    /* maxBufferMs = */ 40000,
                    /* bufferForPlaybackMs = */ 750,
                    /* bufferForPlaybackAfterRebufferMs = */ 1500
                )
                .build()
        }

        val dataSourceFactory = DefaultDataSource.Factory(context, okHttpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)

        return ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(if (isAudioContent) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ false
            )
            .build()
    }

    /**
     * AccessGrab Canlı Radyo Oynatıcı (Media3 ExoPlayer 0.5 sn Hızlı Başlatma + Çift Katmanlı Yedek):
     * HTTPS radyoları önce doğrudan 0.5 saniyede açar; HTTP yayınlarda veya doğrudan bağlantı hatasında
     * otomatik olarak AccessGrab düşük gecikmeli sunucu vekiline geçer.
     */
    fun playLiveRadio(
        station: RadioStationItem,
        stationList: List<RadioStationItem> = emptyList(),
        context: Context,
        prefs: PreferencesManager? = null
    ) {
        appContext = context.applicationContext
        if (prefs != null) prefsManager = prefs
        else if (prefsManager == null) prefsManager = PreferencesManager(context.applicationContext)

        if (stationList.isNotEmpty()) {
            val idx = stationList.indexOfFirst { it.streamUrl == station.streamUrl }
            if (idx >= 0) {
                radioQueue = stationList
                radioIndex = idx
            } else {
                radioQueue = listOf(station) + stationList
                radioIndex = 0
            }
        } else if (radioQueue.isEmpty()) {
            radioQueue = listOf(station)
            radioIndex = 0
        } else {
            val idx = radioQueue.indexOfFirst { it.streamUrl == station.streamUrl }
            if (idx >= 0) {
                radioIndex = idx
            } else {
                radioQueue = listOf(station) + radioQueue
                radioIndex = 0
            }
        }

        cancelAutoNextCountdown()
        saveCurrentPositionIfApplicable()
        stopInternal()

        val radioFileItem = DownloadedMediaFile(
            file = File(context.cacheDir, "AccessGrab_Canli_Radyo.mp3"),
            name = station.name,
            sizeBytes = 0L,
            formattedSize = "Canlı Radyo",
            lastModified = System.currentTimeMillis(),
            formattedDate = station.city,
            isAudio = true,
            extension = "CANLI RADYO"
        )

        val currentBoost = _state.value.volumeBoostPercent
        val currentProfile = _state.value.soundProfile

        _state.value = PlayerState(
            currentFile = radioFileItem,
            isRemotePreview = true,
            remoteMediaUrl = null,
            isLiveRadio = true,
            rawRadioStreamUrl = station.streamUrl,
            radioSubtitle = "${station.genre} • ${station.city}",
            isBuffering = true,
            isPlaying = false,
            currentPositionMs = 0,
            durationMs = 0,
            playbackSpeed = 1.0f,
            volumeBoostPercent = currentBoost,
            soundProfile = currentProfile,
            isRepeatOne = false,
            isShuffleEnabled = false,
            isFullscreen = false,
            hasPrevious = radioIndex > 0,
            hasNext = radioIndex + 1 < radioQueue.size,
            nextTitle = radioQueue.getOrNull(radioIndex + 1)?.name,
            queuePositionText = if (radioQueue.size > 1) "${radioIndex + 1} / ${radioQueue.size}" else ""
        )

        requestAudioFocus()
        ensureMediaSession("Radyo: ${station.name}")

        val rawUrl = station.streamUrl.trim()
        val proxyStreamUrl = AccessGrabApi.buildRadioStreamUrl(rawUrl)
        val canTryDirectHttps = rawUrl.startsWith("https://", ignoreCase = true) &&
            !rawUrl.endsWith(".pls", ignoreCase = true) &&
            !rawUrl.endsWith(".m3u", ignoreCase = true)

        startRadioExoAttempt(
            ctx = context.applicationContext,
            station = station,
            playUrl = if (canTryDirectHttps) rawUrl else proxyStreamUrl,
            fallbackProxyUrl = if (canTryDirectHttps) proxyStreamUrl else null
        )
    }

    private fun startRadioExoAttempt(
        ctx: Context,
        station: RadioStationItem,
        playUrl: String,
        fallbackProxyUrl: String?
    ) {
        try {
            val player = buildExoPlayer(ctx, isLiveRadio = true, isAudioContent = true)
            var usedFallback = false

            player.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    applyAudioEffectsToSession(audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            _state.value = _state.value.copy(isBuffering = true)
                        }
                        Player.STATE_READY -> {
                            applyAudioEffectsToSession(player.audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                            _state.value = _state.value.copy(
                                isBuffering = false,
                                isPlaying = player.playWhenReady
                            )
                            refreshQueueFlags()
                            updateNotification()
                        }
                        Player.STATE_ENDED -> {
                            if (!usedFallback && fallbackProxyUrl != null) {
                                usedFallback = true
                                AppLogger.log("RADIO_FALLBACK", "Doğrudan radyo bitti, sunucu vekiline geçiliyor: ${station.name}")
                                releaseCurrentExoOnly()
                                startRadioExoAttempt(ctx, station, fallbackProxyUrl, null)
                            }
                        }
                        else -> {}
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (_state.value.isLiveRadio) {
                        _state.value = _state.value.copy(
                            isPlaying = isPlaying,
                            isBuffering = if (isPlaying) false else _state.value.isBuffering
                        )
                        updateMediaSessionState()
                        updateNotification()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!usedFallback && fallbackProxyUrl != null) {
                        usedFallback = true
                        AppLogger.log("RADIO_FALLBACK", "Doğrudan radyo açılamadı (${error.message}), sunucu vekiline geçiliyor: ${station.name}")
                        releaseCurrentExoOnly()
                        startRadioExoAttempt(ctx, station, fallbackProxyUrl, null)
                        return
                    }
                    AppLogger.log("RADIO_ERR", "Radyo yayını açılamadı: ${station.name} (${error.message})")
                    val errText = "${station.name} radyo yayını şu an yanıt vermiyor. Lütfen listeden başka bir radyo seçin."
                    stop()
                    _state.value = _state.value.copy(errorAnnouncement = errText)
                }
            })

            val mediaSource: MediaSource = if (playUrl.contains(".m3u8", ignoreCase = true)) {
                HlsMediaSource.Factory(okHttpDataSourceFactory).createMediaSource(MediaItem.fromUri(playUrl))
            } else {
                DefaultMediaSourceFactory(ctx)
                    .setDataSourceFactory(okHttpDataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(playUrl))
            }

            exoPlayer = player
            player.setMediaSource(mediaSource)
            player.playWhenReady = true
            player.prepare()
            AppLogger.log("RADIO_START", "Canlı radyo başlatıldı: ${station.name} (direct=${fallbackProxyUrl != null})")
        } catch (e: Exception) {
            AppLogger.log("RADIO_ERR", "Canlı radyo hatası: ${station.name}", e)
            if (fallbackProxyUrl != null) {
                releaseCurrentExoOnly()
                startRadioExoAttempt(ctx, station, fallbackProxyUrl, null)
            } else {
                stop()
                _state.value = _state.value.copy(
                    errorAnnouncement = "${station.name} radyo yayını başlatılamadı."
                )
            }
        }
    }

    /**
     * Simultane Türkçe Sesli Dublaj Modu:
     * Yabancı dildeki videonun orijinal sesini %18-20 seviyesine (belgesel modu) kısar ve
     * videodaki konuşmaları zaman damgalarına tam senkronize olarak Türkçe seslendirir.
     */
    fun toggleTurkishDubbing(context: Context): Boolean {
        val s = _state.value
        if (!s.isRemotePreview || s.isLiveRadio || s.remoteMediaUrl.isNullOrBlank()) {
            return false
        }

        if (s.isDubbingEnabled) {
            disableDubbingInternal(restoreVolume = true)
            _state.value = _state.value.copy(
                isDubbingEnabled = false,
                isDubbingLoading = false,
                dubbingStatusText = "",
                currentDubbingSubtitle = ""
            )
            return false
        }

        val targetUrl = s.remoteMediaUrl
        appContext = context.applicationContext
        _state.value = s.copy(
            isDubbingEnabled = true,
            isDubbingLoading = true,
            dubbingStatusText = "Türkçe dublaj hazırlanıyor…",
            currentDubbingSubtitle = ""
        )

        ensureDubbingTtsInitialized(context.applicationContext)

        dubbingJob?.cancel()
        dubbingJob = scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    AccessGrabApi.service.getTurkishDubbing(ExtractRequest(url = targetUrl))
                }
                if (!_state.value.isDubbingEnabled || _state.value.remoteMediaUrl != targetUrl) {
                    return@launch
                }
                if (!res.success || res.cues.isEmpty()) {
                    disableDubbingInternal(restoreVolume = true)
                    _state.value = _state.value.copy(
                        isDubbingEnabled = false,
                        isDubbingLoading = false,
                        dubbingStatusText = "",
                        errorAnnouncement = "Bu videoda seslendirilebilecek konuşma altyazısı bulunamadı."
                    )
                    return@launch
                }

                dubbingCues = res.cues
                lastSpokenCueIndex = -1
                lastSyncedPosMs = exoPlayer?.currentPosition?.toInt() ?: 0
                exoPlayer?.volume = 0.20f

                _state.value = _state.value.copy(
                    isDubbingLoading = false,
                    dubbingStatusText = "Simultane Türkçe Dublaj Açık (${res.cueCount} cümle)",
                    errorAnnouncement = "Simultane Türkçe dublaj başladı. Orijinal ses kısıldı."
                )

                runDubbingSyncLoop(targetUrl)
            } catch (e: Exception) {
                val msg = AccessGrabApi.extractReadableErrorMessage(
                    e,
                    "Bu video için Türkçe dublaj metni alınamadı."
                )
                disableDubbingInternal(restoreVolume = true)
                _state.value = _state.value.copy(
                    isDubbingEnabled = false,
                    isDubbingLoading = false,
                    dubbingStatusText = "",
                    errorAnnouncement = msg
                )
            }
        }
        return true
    }

    private fun ensureDubbingTtsInitialized(ctx: Context) {
        if (dubbingTts != null) return
        try {
            dubbingTts = TextToSpeech(ctx) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val trLocale = Locale("tr", "TR")
                    dubbingTts?.language = trLocale
                    dubbingTts?.setAudioAttributes(
                        PlatformAudioAttributes.Builder()
                            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    dubbingTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            isTtsCurrentlySpeaking = true
                            scope.launch {
                                if (_state.value.isDubbingEnabled) {
                                    exoPlayer?.volume = 0.18f
                                }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            isTtsCurrentlySpeaking = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isTtsCurrentlySpeaking = false
                        }
                    })
                    dubbingTtsReady = true
                }
            }
        } catch (_: Exception) {}
    }

    private suspend fun runDubbingSyncLoop(expectedUrl: String) {
        while (_state.value.isDubbingEnabled && _state.value.remoteMediaUrl == expectedUrl) {
            val player = exoPlayer
            if (player != null && player.isPlaying && dubbingTtsReady && dubbingCues.isNotEmpty()) {
                val posMs = player.currentPosition.toInt().coerceAtLeast(0)
                // Kullanıcı ileri veya geri sardıysa cümle işaretçisini sıfırla
                if (kotlin.math.abs(posMs - lastSyncedPosMs) > 2800) {
                    dubbingTts?.stop()
                    isTtsCurrentlySpeaking = false
                    lastSpokenCueIndex = dubbingCues.indexOfLast { it.endMs <= posMs }
                }
                lastSyncedPosMs = posMs

                val activeIdx = dubbingCues.indexOfFirst { cue ->
                    posMs >= (cue.startMs - 180) && posMs < (cue.endMs - 150)
                }

                if (activeIdx >= 0 && activeIdx != lastSpokenCueIndex) {
                    val cue = dubbingCues[activeIdx]
                    lastSpokenCueIndex = activeIdx
                    val cueDurSec = ((cue.endMs - posMs).coerceAtLeast(1200)) / 1000f
                    // Türkçe ortalama okuma hızı ~13.5 karakter/sn -> uzun cümlede hızı hafif artır ki senkron kaçmasın
                    val neededCharsPerSec = cue.text.length / cueDurSec
                    val adaptiveRate = ((neededCharsPerSec / 13.0f) * _state.value.playbackSpeed)
                        .coerceIn(1.0f, 1.48f)

                    dubbingTts?.setSpeechRate(adaptiveRate)
                    player.volume = 0.18f
                    _state.value = _state.value.copy(currentDubbingSubtitle = cue.text)

                    val queueMode = if (isTtsCurrentlySpeaking && (posMs - cue.startMs) < 500) {
                        TextToSpeech.QUEUE_FLUSH
                    } else {
                        TextToSpeech.QUEUE_FLUSH
                    }
                    val params = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                    }
                    dubbingTts?.speak(cue.text, queueMode, params, "ag_dub_$activeIdx")
                } else if (activeIdx < 0 && !isTtsCurrentlySpeaking) {
                    // Konuşma olmayan müzik/sessizlik boşluğunda orijinal sesi hafifçe (%45) duyur
                    val nextCue = dubbingCues.firstOrNull { it.startMs > posMs }
                    if (nextCue == null || (nextCue.startMs - posMs) > 2500) {
                        player.volume = 0.45f
                    }
                }
            }
            delay(220)
        }
    }

    private fun disableDubbingInternal(restoreVolume: Boolean) {
        dubbingJob?.cancel()
        dubbingJob = null
        dubbingCues = emptyList()
        lastSpokenCueIndex = -1
        isTtsCurrentlySpeaking = false
        try {
            dubbingTts?.stop()
        } catch (_: Exception) {}
        if (restoreVolume) {
            try {
                exoPlayer?.volume = 1.0f
            } catch (_: Exception) {}
        }
    }

    fun toggleHdQuality(): Boolean {
        val currentState = _state.value
        if (currentState.isLiveRadio) return currentState.isHdQuality
        val nextHd = !currentState.isHdQuality
        prefsManager?.setHdPreviewEnabled(nextHd)
        _state.value = currentState.copy(isHdQuality = nextHd)

        val ctx = appContext
        val remoteUrl = currentState.remoteMediaUrl
        val title = currentState.currentFile?.name
        if (currentState.isRemotePreview && ctx != null && !remoteUrl.isNullOrBlank() && !title.isNullOrBlank()) {
            val pos = currentState.currentPositionMs
            playRemotePreviewInternal(
                title = title,
                mediaUrl = remoteUrl,
                context = ctx,
                forceFromStart = false,
                keepFullscreen = currentState.isFullscreen,
                overridePositionMs = pos
            )
        }
        return nextHd
    }

    fun playRemotePreview(
        title: String,
        mediaUrl: String,
        context: Context,
        prefs: PreferencesManager? = null,
        forceFromStart: Boolean = false,
        queue: List<SearchResultItem>? = null,
        author: String = ""
    ): Int {
        appContext = context.applicationContext
        if (prefs != null) {
            prefsManager = prefs
        } else if (prefsManager == null) {
            prefsManager = PreferencesManager(context.applicationContext)
        }

        if (!queue.isNullOrEmpty()) {
            val idx = queue.indexOfFirst { it.url == mediaUrl }
            if (idx >= 0) {
                remoteQueue = queue
                remoteIndex = idx
            } else {
                val head = SearchResultItem(
                    platform = "Video",
                    title = title,
                    author = author,
                    duration = 0,
                    durationFormatted = "",
                    thumbnail = "",
                    url = mediaUrl
                )
                remoteQueue = listOf(head) + queue
                remoteIndex = 0
            }
        } else {
            val existingIdx = remoteQueue.indexOfFirst { it.url == mediaUrl }
            if (existingIdx >= 0 && remoteQueue.size > 1) {
                remoteIndex = existingIdx
            } else {
                remoteQueue = listOf(
                    SearchResultItem(
                        platform = "Video",
                        title = title,
                        author = author,
                        duration = 0,
                        durationFormatted = "",
                        thumbnail = "",
                        url = mediaUrl
                    )
                )
                remoteIndex = 0
            }
        }

        val resumed = playRemotePreviewInternal(
            title = title,
            mediaUrl = mediaUrl,
            context = context,
            forceFromStart = forceFromStart,
            keepFullscreen = _state.value.isFullscreen
        )

        if (remoteQueue.size <= 1 || remoteIndex >= remoteQueue.size - 1) {
            fetchAndAppendRelatedVideos(mediaUrl = mediaUrl, title = title, author = author)
        }

        return resumed
    }

    private fun fetchAndAppendRelatedVideos(mediaUrl: String, title: String, author: String) {
        relatedFetchJob?.cancel()
        relatedFetchJob = scope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    AccessGrabApi.service.getRelatedVideos(
                        RelatedRequest(url = mediaUrl, title = title, author = author, limit = 8)
                    )
                }
                if (response.results.isNotEmpty() && _state.value.isRemotePreview && !_state.value.isLiveRadio) {
                    val existingUrls = remoteQueue.map { it.url }.toHashSet()
                    val fresh = response.results.filterNot { existingUrls.contains(it.url) }
                    if (fresh.isNotEmpty()) {
                        remoteQueue = remoteQueue + fresh
                        refreshQueueFlags()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun refreshQueueFlags() {
        val s = _state.value
        if (!s.isActive) return
        if (s.isLiveRadio) {
            val hasPrev = radioIndex > 0
            val hasNxt = radioIndex + 1 < radioQueue.size
            val nxtTitle = radioQueue.getOrNull(radioIndex + 1)?.name
            val posTxt = if (radioQueue.size > 1) "${radioIndex + 1} / ${radioQueue.size}" else ""
            _state.value = s.copy(
                hasPrevious = hasPrev,
                hasNext = hasNxt,
                nextTitle = nxtTitle,
                queuePositionText = posTxt
            )
        } else if (s.isRemotePreview) {
            val hasPrev = remoteIndex > 0 || (s.isShuffleEnabled && remoteQueue.size > 1)
            val hasNxt = remoteIndex + 1 < remoteQueue.size || (s.isShuffleEnabled && remoteQueue.size > 1)
            val nxtTitle = if (s.isShuffleEnabled && remoteQueue.size > 1) "Karışık Sıradaki" else remoteQueue.getOrNull(remoteIndex + 1)?.title
            val posTxt = if (remoteQueue.size > 1) "${remoteIndex + 1} / ${remoteQueue.size}" else ""
            _state.value = s.copy(
                hasPrevious = hasPrev,
                hasNext = hasNxt,
                nextTitle = nxtTitle,
                queuePositionText = posTxt
            )
        } else {
            val currentPath = s.currentFile?.file?.absolutePath
            val idx = if (currentPath != null) playlist.indexOfFirst { it.file.absolutePath == currentPath } else -1
            val hasPrev = idx > 0 || (s.isShuffleEnabled && playlist.size > 1)
            val hasNxt = (idx >= 0 && idx + 1 < playlist.size) || (s.isShuffleEnabled && playlist.size > 1)
            val nxtTitle = if (s.isShuffleEnabled && playlist.size > 1) "Karışık Sıradaki" else if (idx >= 0 && idx + 1 < playlist.size) playlist[idx + 1].name else null
            val posTxt = if (idx >= 0 && playlist.size > 1) "${idx + 1} / ${playlist.size}" else ""
            _state.value = s.copy(
                hasPrevious = hasPrev,
                hasNext = hasNxt,
                nextTitle = nxtTitle,
                queuePositionText = posTxt
            )
        }
        updateMediaSessionState()
    }

    private fun playRemotePreviewInternal(
        title: String,
        mediaUrl: String,
        context: Context,
        forceFromStart: Boolean = false,
        keepFullscreen: Boolean = false,
        overridePositionMs: Int? = null
    ): Int {
        cancelAutoNextCountdown()
        saveCurrentPositionIfApplicable()
        stopInternal()

        val savedPos = when {
            overridePositionMs != null -> overridePositionMs
            !forceFromStart -> prefsManager?.getSavedPlaybackPosition(title) ?: 0
            else -> {
                prefsManager?.clearSavedPlaybackPosition(title)
                0
            }
        }

        prefsManager?.addWatchOrDownloadHistory(title = title, url = mediaUrl, actionType = "İzlendi")

        val isHd = prefsManager?.isHdPreviewEnabled?.value ?: true
        val nextUrl = remoteQueue.getOrNull(remoteIndex + 1)?.url
        val serverFallbackUrl = AccessGrabApi.buildPreviewUrl(
            mediaUrl = mediaUrl,
            quality = if (isHd) "hd" else "sd",
            nextUrl = nextUrl
        )
        val isSoundCloudAudio = mediaUrl.contains("soundcloud.com", ignoreCase = true) ||
            mediaUrl.contains("snd.sc", ignoreCase = true)

        val previewItem = DownloadedMediaFile(
            file = File(context.cacheDir, if (isSoundCloudAudio) "Canli_Ses.mp3" else "Canli_Onizleme.mp4"),
            name = title,
            sizeBytes = 0L,
            formattedSize = if (isHd) "HD Canlı Akış" else "SD Canlı Akış",
            lastModified = System.currentTimeMillis(),
            formattedDate = "Canlı Oynatıcı",
            isAudio = isSoundCloudAudio,
            extension = if (isSoundCloudAudio) "CANLI SES" else "CANLI VIDEO"
        )

        val currentSpeed = _state.value.playbackSpeed
        val currentBoost = _state.value.volumeBoostPercent
        val currentProfile = _state.value.soundProfile
        val currentRepeat = _state.value.isRepeatOne
        val currentShuffle = _state.value.isShuffleEnabled

        _state.value = PlayerState(
            currentFile = previewItem,
            isRemotePreview = true,
            remoteMediaUrl = mediaUrl,
            isLiveRadio = false,
            isBuffering = true,
            isPlaying = false,
            currentPositionMs = savedPos,
            durationMs = 0,
            playbackSpeed = currentSpeed,
            volumeBoostPercent = currentBoost,
            soundProfile = currentProfile,
            isRepeatOne = currentRepeat,
            isShuffleEnabled = currentShuffle,
            isFullscreen = keepFullscreen && !isSoundCloudAudio,
            isHdQuality = isHd,
            hasPrevious = remoteIndex > 0,
            hasNext = remoteIndex + 1 < remoteQueue.size,
            nextTitle = remoteQueue.getOrNull(remoteIndex + 1)?.title,
            queuePositionText = if (remoteQueue.size > 1) "${remoteIndex + 1} / ${remoteQueue.size}" else ""
        )

        requestAudioFocus()
        ensureMediaSession(title)

        val appCtx = context.applicationContext
        streamResolveJob = scope.launch {
            var onDeviceSource: MediaSource? = null
            if (OnDeviceYouTubeResolver.isYouTubeSingleVideoUrl(mediaUrl)) {
                val resolved = OnDeviceYouTubeResolver.resolve(mediaUrl)
                if (resolved != null) {
                    val targetHeight = if (isHd) 720 else 360
                    val progFactory = ProgressiveMediaSource.Factory(okHttpDataSourceFactory)
                    val vidOnly = resolved.pickVideoOnlyMp4(targetHeight)
                    val audM4a = resolved.bestAudioM4aUrl
                    val progMp4 = resolved.pickProgressiveMp4(targetHeight)

                    onDeviceSource = when {
                        vidOnly != null && !audM4a.isNullOrBlank() -> {
                            MergingMediaSource(
                                progFactory.createMediaSource(MediaItem.fromUri(vidOnly.url)),
                                progFactory.createMediaSource(MediaItem.fromUri(audM4a))
                            )
                        }
                        progMp4 != null -> {
                            progFactory.createMediaSource(MediaItem.fromUri(progMp4.url))
                        }
                        !resolved.hlsUrl.isNullOrBlank() -> {
                            HlsMediaSource.Factory(okHttpDataSourceFactory)
                                .createMediaSource(MediaItem.fromUri(resolved.hlsUrl))
                        }
                        else -> null
                    }
                }
            }

            if (_state.value.remoteMediaUrl != mediaUrl) return@launch

            startRemoteVideoExoAttempt(
                ctx = appCtx,
                title = title,
                mediaUrl = mediaUrl,
                isSoundCloudAudio = isSoundCloudAudio,
                primarySource = onDeviceSource,
                serverFallbackUrl = serverFallbackUrl,
                savedPos = savedPos,
                overridePositionMs = overridePositionMs
            )
        }
        return savedPos
    }

    private fun startRemoteVideoExoAttempt(
        ctx: Context,
        title: String,
        mediaUrl: String,
        isSoundCloudAudio: Boolean,
        primarySource: MediaSource?,
        serverFallbackUrl: String?,
        savedPos: Int,
        overridePositionMs: Int?
    ) {
        try {
            val player = buildExoPlayer(ctx, isLiveRadio = false, isAudioContent = isSoundCloudAudio)
            var didSeekInitial = false
            var usedServerFallback = primarySource == null

            player.repeatMode = if (_state.value.isRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
            if (!isSoundCloudAudio) {
                activeSurfaceHolder?.let { holder ->
                    try { player.setVideoSurfaceHolder(holder) } catch (_: Exception) {}
                }
            }

            player.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    applyAudioEffectsToSession(audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        _state.value = _state.value.copy(
                            videoWidth = videoSize.width,
                            videoHeight = videoSize.height
                        )
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            _state.value = _state.value.copy(isBuffering = true)
                        }
                        Player.STATE_READY -> {
                            if (!isSoundCloudAudio) {
                                activeSurfaceHolder?.let { holder ->
                                    try { player.setVideoSurfaceHolder(holder) } catch (_: Exception) {}
                                }
                            }
                            applyAudioEffectsToSession(player.audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                            val totalDur = player.duration.takeIf { it > 0 }?.toInt() ?: 0
                            if (!didSeekInitial) {
                                didSeekInitial = true
                                val targetSeek = if (overridePositionMs != null && overridePositionMs > 1000 && (totalDur <= 0 || overridePositionMs < totalDur - 1500)) {
                                    overridePositionMs
                                } else if (savedPos > 4000 && (totalDur <= 0 || savedPos < totalDur - 3000)) {
                                    savedPos
                                } else 0
                                if (targetSeek > 0) {
                                    try { player.seekTo(targetSeek.toLong()) } catch (_: Exception) {}
                                }
                            }
                            _state.value = _state.value.copy(
                                isBuffering = false,
                                isPlaying = player.playWhenReady,
                                currentPositionMs = player.currentPosition.coerceAtLeast(0L).toInt(),
                                durationMs = totalDur
                            )
                            refreshQueueFlags()
                            updateNotification()
                            startProgressTicker()
                        }
                        Player.STATE_ENDED -> {
                            if (_state.value.isRepeatOne) {
                                restartFromBeginning()
                            } else {
                                prefsManager?.clearSavedPlaybackPosition(title)
                                onTrackFinished()
                            }
                        }
                        else -> {}
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (_state.value.isRemotePreview && !_state.value.isLiveRadio) {
                        if (!isPlaying && _state.value.isDubbingEnabled) {
                            try { dubbingTts?.stop() } catch (_: Exception) {}
                            isTtsCurrentlySpeaking = false
                        }
                        _state.value = _state.value.copy(isPlaying = isPlaying)
                        updateMediaSessionState()
                        updateNotification()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!usedServerFallback && serverFallbackUrl != null) {
                        usedServerFallback = true
                        OnDeviceYouTubeResolver.invalidate(mediaUrl)
                        AppLogger.log("PREVIEW_FALLBACK", "Cihaz içi akış hata verdi (${error.message}), sunucu akışına geçiliyor: $title")
                        val curPos = player.currentPosition.coerceAtLeast(0L).toInt()
                        releaseCurrentExoOnly()
                        startRemoteVideoExoAttempt(
                            ctx = ctx,
                            title = title,
                            mediaUrl = mediaUrl,
                            isSoundCloudAudio = isSoundCloudAudio,
                            primarySource = null,
                            serverFallbackUrl = serverFallbackUrl,
                            savedPos = savedPos,
                            overridePositionMs = if (curPos > 1500) curPos else overridePositionMs
                        )
                        return
                    }
                    AppLogger.log("PREVIEW_ERR", "Canlı video oynatma hatası: ${error.message} ($title)")
                    stop()
                    _state.value = _state.value.copy(
                        errorAnnouncement = "Medya oynatılamadı. Bağlantıyı kontrol edip tekrar deneyebilirsiniz."
                    )
                }
            })

            val sourceToPlay: MediaSource = primarySource ?: DefaultMediaSourceFactory(ctx)
                .setDataSourceFactory(okHttpDataSourceFactory)
                .createMediaSource(MediaItem.fromUri(serverFallbackUrl!!))

            exoPlayer = player
            player.setMediaSource(sourceToPlay)
            player.playWhenReady = true
            player.prepare()
            AppLogger.log("PREVIEW_START", "Canlı oynatıcı başlatıldı: $title (onDevice=${primarySource != null})")
        } catch (e: Exception) {
            AppLogger.log("PREVIEW_ERR", "Canlı oynatıcı açılamadı: $title", e)
            stop()
        }
    }

    fun playMedia(
        target: DownloadedMediaFile,
        currentList: List<DownloadedMediaFile> = emptyList(),
        context: Context? = null,
        prefs: PreferencesManager? = null,
        forceFromStart: Boolean = false
    ): Int {
        if (context != null) appContext = context.applicationContext
        if (prefs != null) prefsManager = prefs
        if (currentList.isNotEmpty()) {
            playlist = currentList
        } else if (playlist.isEmpty()) {
            playlist = listOf(target)
        }

        cancelAutoNextCountdown()
        saveCurrentPositionIfApplicable()
        stopInternal()

        val savedPos = if (!forceFromStart) {
            prefsManager?.getSavedPlaybackPosition(target.name) ?: 0
        } else {
            prefsManager?.clearSavedPlaybackPosition(target.name)
            0
        }

        val currentSpeed = _state.value.playbackSpeed
        val currentBoost = _state.value.volumeBoostPercent
        val currentProfile = _state.value.soundProfile
        val currentRepeat = _state.value.isRepeatOne
        val currentShuffle = _state.value.isShuffleEnabled
        val keepFullscreen = _state.value.isFullscreen && !target.isAudio
        val idx = playlist.indexOfFirst { it.file.absolutePath == target.file.absolutePath }

        _state.value = PlayerState(
            currentFile = target,
            isRemotePreview = false,
            isLiveRadio = false,
            isBuffering = false,
            isPlaying = false,
            currentPositionMs = savedPos,
            durationMs = 0,
            playbackSpeed = currentSpeed,
            volumeBoostPercent = currentBoost,
            soundProfile = currentProfile,
            isRepeatOne = currentRepeat,
            isShuffleEnabled = currentShuffle,
            isFullscreen = keepFullscreen,
            isHdQuality = prefsManager?.isHdPreviewEnabled?.value ?: true,
            hasPrevious = idx > 0,
            hasNext = idx >= 0 && idx + 1 < playlist.size,
            nextTitle = if (idx >= 0 && idx + 1 < playlist.size) playlist[idx + 1].name else null,
            queuePositionText = if (idx >= 0 && playlist.size > 1) "${idx + 1} / ${playlist.size}" else ""
        )

        requestAudioFocus()
        ensureMediaSession(target.name)

        val ctx = appContext ?: return 0
        try {
            val player = buildExoPlayer(ctx, isLiveRadio = false, isAudioContent = target.isAudio)
            var didSeekInitial = false

            player.repeatMode = if (currentRepeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.playbackParameters = PlaybackParameters(currentSpeed)
            if (!target.isAudio) {
                activeSurfaceHolder?.let { holder ->
                    try { player.setVideoSurfaceHolder(holder) } catch (_: Exception) {}
                }
            }

            player.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    applyAudioEffectsToSession(audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        _state.value = _state.value.copy(
                            videoWidth = videoSize.width,
                            videoHeight = videoSize.height
                        )
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> {
                            if (!target.isAudio) {
                                activeSurfaceHolder?.let { holder ->
                                    try { player.setVideoSurfaceHolder(holder) } catch (_: Exception) {}
                                }
                            }
                            applyAudioEffectsToSession(player.audioSessionId, _state.value.volumeBoostPercent, _state.value.soundProfile)
                            val totalDur = player.duration.takeIf { it > 0 }?.toInt() ?: 0
                            var resumeTarget = 0
                            if (!didSeekInitial) {
                                didSeekInitial = true
                                if (savedPos in 5001 until (totalDur - 3000).coerceAtLeast(5002)) {
                                    player.seekTo(savedPos.toLong())
                                    resumeTarget = savedPos
                                }
                            } else {
                                resumeTarget = player.currentPosition.coerceAtLeast(0L).toInt()
                            }
                            _state.value = _state.value.copy(
                                currentFile = target,
                                isBuffering = false,
                                isPlaying = player.playWhenReady,
                                currentPositionMs = resumeTarget,
                                durationMs = totalDur,
                                playbackSpeed = currentSpeed
                            )
                            refreshQueueFlags()
                            updateNotification()
                            startProgressTicker()
                        }
                        Player.STATE_ENDED -> {
                            if (_state.value.isRepeatOne) {
                                restartFromBeginning()
                            } else {
                                prefsManager?.clearSavedPlaybackPosition(target.name)
                                onTrackFinished()
                            }
                        }
                        else -> {}
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    AppLogger.log("PLAYER_ERR", "ExoPlayer hatası: ${error.message} (${target.name})")
                    stop()
                }
            })

            exoPlayer = player
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(target.file)))
            player.playWhenReady = true
            player.prepare()
            AppLogger.log("PLAYER_START", "Oynatıcı başlatıldı: ${target.name} (resumeMs=$savedPos)")
            return savedPos
        } catch (e: Exception) {
            AppLogger.log("PLAYER_ERR", "Medya açılamadı: ${target.name}", e)
            stop()
            return 0
        }
    }

    private fun onTrackFinished() {
        progressJob?.cancel()
        progressJob = null
        disableDubbingInternal(restoreVolume = true)
        refreshQueueFlags()
        val s = _state.value
        val dur = s.durationMs
        _state.value = s.copy(
            isPlaying = false,
            currentPositionMs = dur,
            isDubbingEnabled = false,
            isDubbingLoading = false,
            dubbingStatusText = "",
            currentDubbingSubtitle = ""
        )
        updateMediaSessionState()
        updateNotification()

        val autoNext = prefsManager?.isAutoNextEnabled?.value ?: true
        if (s.hasNext && autoNext) {
            autoNextJob?.cancel()
            autoNextJob = scope.launch {
                for (sec in 5 downTo 1) {
                    _state.value = _state.value.copy(autoNextCountdownSec = sec)
                    delay(1000L)
                }
                _state.value = _state.value.copy(autoNextCountdownSec = null)
                playNext()
            }
        } else if (!s.hasNext && !s.isRemotePreview) {
            stop()
        }
    }

    fun skipAutoNextNow() {
        cancelAutoNextCountdown()
        playNext()
    }

    fun cancelAutoNextCountdown() {
        autoNextJob?.cancel()
        autoNextJob = null
        if (_state.value.autoNextCountdownSec != null) {
            _state.value = _state.value.copy(autoNextCountdownSec = null)
        }
    }

    fun cycleVolumeBoost(): Int {
        val current = _state.value.volumeBoostPercent
        val idx = availableBoosts.indexOfFirst { it == current }
        val nextBoost = availableBoosts[(idx + 1) % availableBoosts.size]
        _state.value = _state.value.copy(volumeBoostPercent = nextBoost)
        exoPlayer?.let { applyAudioEffectsToSession(it.audioSessionId, nextBoost, _state.value.soundProfile) }
        return nextBoost
    }

    private fun applyAudioEffectsToSession(sessionId: Int, boostPercent: Int, profile: SoundProfile) {
        if (sessionId <= 0 || sessionId == C.AUDIO_SESSION_ID_UNSET) return

        // 1. Ses Güçlendirici (%100 / %150 / %200)
        try {
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            if (boostPercent > 100) {
                val gainMb = if (boostPercent >= 200) 3000 else 1500
                loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                    setTargetGain(gainMb)
                    enabled = true
                }
            }
        } catch (_: Exception) {}

        // 2. Bas Güçlendirici ve Ekolayzır Ses Profilleri
        try {
            bassBoostEffect?.release()
            bassBoostEffect = null
            equalizerEffect?.release()
            equalizerEffect = null

            if (profile == SoundProfile.NORMAL) return

            if (profile == SoundProfile.BASS_BOOST || profile == SoundProfile.ACOUSTIC) {
                try {
                    bassBoostEffect = BassBoost(0, sessionId).apply {
                        if (strengthSupported) {
                            setStrength(if (profile == SoundProfile.BASS_BOOST) 880.toShort() else 450.toShort())
                        }
                        enabled = true
                    }
                } catch (_: Exception) {}
            }

            try {
                val eq = Equalizer(0, sessionId)
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minLvl = range[0].toInt()
                val maxLvl = range[1].toInt()

                for (b in 0 until bands) {
                    val bandIdx = b.toShort()
                    val centerHz = eq.getCenterFreq(bandIdx) / 1000
                    val targetMb: Int = when (profile) {
                        SoundProfile.BASS_BOOST -> when {
                            centerHz < 160 -> (maxLvl * 0.80).toInt()
                            centerHz < 400 -> (maxLvl * 0.35).toInt()
                            else -> 0
                        }
                        SoundProfile.CLEAR_VOICE -> when {
                            centerHz < 180 -> (minLvl * 0.45).toInt()
                            centerHz in 900..4500 -> (maxLvl * 0.75).toInt()
                            else -> (maxLvl * 0.20).toInt()
                        }
                        SoundProfile.ACOUSTIC -> when {
                            centerHz < 200 -> (maxLvl * 0.45).toInt()
                            centerHz in 800..2500 -> (maxLvl * 0.15).toInt()
                            centerHz > 4000 -> (maxLvl * 0.65).toInt()
                            else -> 0
                        }
                        SoundProfile.NORMAL -> 0
                    }
                    eq.setBandLevel(bandIdx, targetMb.coerceIn(minLvl, maxLvl).toShort())
                }
                eq.enabled = true
                equalizerEffect = eq
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    fun restartFromBeginning() {
        if (_state.value.isLiveRadio) return
        cancelAutoNextCountdown()
        val current = _state.value.currentFile ?: return
        prefsManager?.clearSavedPlaybackPosition(current.name)
        val player = exoPlayer
        if (player != null) {
            try {
                lastSpokenCueIndex = -1
                try { dubbingTts?.stop() } catch (_: Exception) {}
                player.seekTo(0L)
                player.playWhenReady = true
                _state.value = _state.value.copy(currentPositionMs = 0, isPlaying = true)
                updateMediaSessionState()
                updateNotification()
                startProgressTicker()
            } catch (_: Exception) {}
        }
    }

    fun togglePlayPause(): Boolean {
        cancelAutoNextCountdown()
        val player = exoPlayer ?: return false
        return if (player.isPlaying || player.playWhenReady) {
            pausedByAudioFocus = false
            pauseInternal()
            false
        } else {
            requestAudioFocus()
            if (!_state.value.isLiveRadio && _state.value.durationMs > 0 && _state.value.currentPositionMs >= _state.value.durationMs - 800) {
                try { player.seekTo(0L) } catch (_: Exception) {}
            }
            resumeInternal()
            true
        }
    }

    private fun pauseInternal() {
        val player = exoPlayer ?: return
        try {
            player.playWhenReady = false
            player.pause()
            try { dubbingTts?.stop() } catch (_: Exception) {}
            isTtsCurrentlySpeaking = false
            val pos = if (_state.value.isLiveRadio) 0 else player.currentPosition.coerceAtLeast(0L).toInt()
            _state.value = _state.value.copy(
                isPlaying = false,
                currentPositionMs = pos
            )
            saveCurrentPositionIfApplicable()
            updateMediaSessionState()
            updateNotification()
        } catch (_: Exception) {}
    }

    private fun resumeInternal() {
        val player = exoPlayer ?: return
        try {
            if (!_state.value.isLiveRadio) {
                player.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
            }
            player.playWhenReady = true
            player.play()
            _state.value = _state.value.copy(isPlaying = true)
            updateMediaSessionState()
            updateNotification()
            startProgressTicker()
        } catch (_: Exception) {}
    }

    fun seekBy(deltaMs: Int) {
        if (_state.value.isLiveRadio) return
        cancelAutoNextCountdown()
        val player = exoPlayer ?: return
        try {
            val dur = player.duration.takeIf { it > 0 }?.toInt() ?: _state.value.durationMs
            val cur = player.currentPosition.coerceAtLeast(0L).toInt()
            val newPos = if (dur > 0) (cur + deltaMs).coerceIn(0, dur) else (cur + deltaMs).coerceAtLeast(0)
            player.seekTo(newPos.toLong())
            _state.value = _state.value.copy(currentPositionMs = newPos)
            saveCurrentPositionIfApplicable()
            updateMediaSessionState()
            updateNotification()
        } catch (_: Exception) {}
    }

    fun seekToMs(targetMs: Int) {
        if (_state.value.isLiveRadio) return
        cancelAutoNextCountdown()
        val player = exoPlayer ?: return
        try {
            val dur = player.duration.takeIf { it > 0 }?.toInt() ?: _state.value.durationMs
            val clamped = if (dur > 0) targetMs.coerceIn(0, dur) else targetMs.coerceAtLeast(0)
            player.seekTo(clamped.toLong())
            player.playWhenReady = true
            _state.value = _state.value.copy(currentPositionMs = clamped, isPlaying = true)
            saveCurrentPositionIfApplicable()
            updateMediaSessionState()
            updateNotification()
            startProgressTicker()
        } catch (_: Exception) {}
    }

    fun cyclePlaybackSpeed(): Float {
        if (_state.value.isLiveRadio) return 1.0f
        val current = _state.value.playbackSpeed
        val idx = availableSpeeds.indexOfFirst { it == current }
        val nextSpeed = availableSpeeds[(idx + 1) % availableSpeeds.size]
        _state.value = _state.value.copy(playbackSpeed = nextSpeed)

        try {
            exoPlayer?.playbackParameters = PlaybackParameters(nextSpeed)
        } catch (_: Exception) {}
        updateMediaSessionState()
        return nextSpeed
    }

    fun playNext(): Boolean {
        cancelAutoNextCountdown()
        val ctx = appContext
        val s = _state.value

        if (s.isLiveRadio) {
            if (ctx != null && radioIndex + 1 < radioQueue.size) {
                radioIndex += 1
                playLiveRadio(radioQueue[radioIndex], radioQueue, ctx, prefsManager)
                return true
            }
            return false
        }

        if (s.isRemotePreview) {
            if (ctx != null && remoteQueue.isNotEmpty()) {
                val nextIdx = if (s.isShuffleEnabled && remoteQueue.size > 1) {
                    val candidates = remoteQueue.indices.filter { it != remoteIndex }
                    candidates[Random.nextInt(candidates.size)]
                } else {
                    remoteIndex + 1
                }
                if (nextIdx in remoteQueue.indices) {
                    remoteIndex = nextIdx
                    val targetItem = remoteQueue[remoteIndex]
                    playRemotePreviewInternal(
                        title = targetItem.title,
                        mediaUrl = targetItem.url,
                        context = ctx,
                        forceFromStart = true,
                        keepFullscreen = s.isFullscreen
                    )
                    if (remoteIndex >= remoteQueue.size - 1) {
                        fetchAndAppendRelatedVideos(
                            mediaUrl = targetItem.url,
                            title = targetItem.title,
                            author = targetItem.author
                        )
                    }
                    return true
                }
            }
            return false
        }

        val currentPath = s.currentFile?.file?.absolutePath ?: return false
        val idx = playlist.indexOfFirst { it.file.absolutePath == currentPath }
        if (playlist.isNotEmpty()) {
            val nextIdx = if (s.isShuffleEnabled && playlist.size > 1) {
                val candidates = playlist.indices.filter { it != idx }
                candidates[Random.nextInt(candidates.size)]
            } else {
                idx + 1
            }
            if (nextIdx in playlist.indices) {
                playMedia(playlist[nextIdx], playlist, appContext, prefsManager, forceFromStart = true)
                return true
            }
        }
        return false
    }

    fun playPrevious(): Boolean {
        cancelAutoNextCountdown()
        val ctx = appContext
        val s = _state.value

        if (s.isLiveRadio) {
            if (ctx != null && radioIndex > 0) {
                radioIndex -= 1
                playLiveRadio(radioQueue[radioIndex], radioQueue, ctx, prefsManager)
                return true
            }
            return false
        }

        if (s.isRemotePreview) {
            if (ctx != null && remoteIndex > 0) {
                remoteIndex -= 1
                val targetItem = remoteQueue[remoteIndex]
                playRemotePreviewInternal(
                    title = targetItem.title,
                    mediaUrl = targetItem.url,
                    context = ctx,
                    forceFromStart = true,
                    keepFullscreen = s.isFullscreen
                )
                return true
            }
            return false
        }

        val currentPath = s.currentFile?.file?.absolutePath ?: return false
        val idx = playlist.indexOfFirst { it.file.absolutePath == currentPath }
        if (idx > 0) {
            playMedia(playlist[idx - 1], playlist, appContext, prefsManager, forceFromStart = true)
            return true
        }
        return false
    }

    fun stop() {
        cancelAutoNextCountdown()
        relatedFetchJob?.cancel()
        relatedFetchJob = null
        pausedByAudioFocus = false
        saveCurrentPositionIfApplicable()
        stopInternal()
        abandonAudioFocus()
        releaseMediaSession()
        PlayerNotificationHelper.cancelNotification(appContext)
        _state.value = PlayerState()
    }

    private fun ensureMediaSession(title: String) {
        val ctx = appContext ?: return
        try {
            if (mediaSession == null) {
                mediaSession = MediaSession(ctx, "AccessGrabMediaSession").apply {
                    setCallback(object : MediaSession.Callback() {
                        override fun onPlay() {
                            if (!_state.value.isPlaying) togglePlayPause()
                        }

                        override fun onPause() {
                            if (_state.value.isPlaying) togglePlayPause()
                        }

                        override fun onSkipToNext() {
                            playNext()
                        }

                        override fun onSkipToPrevious() {
                            playPrevious()
                        }

                        override fun onFastForward() {
                            seekBy(10_000)
                        }

                        override fun onRewind() {
                            seekBy(-10_000)
                        }

                        override fun onStop() {
                            stop()
                        }
                    })
                }
            }
            mediaSession?.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "AccessGrab")
                    .build()
            )
            mediaSession?.isActive = true
            updateMediaSessionState()
        } catch (_: Exception) {}
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        val s = _state.value
        try {
            var actions = PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_STOP
            if (!s.isLiveRadio) {
                actions = actions or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
            }
            if (s.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
            if (s.hasPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS

            val pbState = PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    if (s.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    s.currentPositionMs.toLong(),
                    s.playbackSpeed
                )
                .build()
            session.setPlaybackState(pbState)
        } catch (_: Exception) {}
    }

    private fun releaseMediaSession() {
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
        } catch (_: Exception) {}
        mediaSession = null
    }

    private fun requestAudioFocus() {
        val ctx = appContext ?: return
        try {
            if (audioManager == null) {
                audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            }
            val am = audioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        PlatformAudioAttributes.Builder()
                            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        } catch (_: Exception) {}
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        } catch (_: Exception) {}
    }

    private fun saveCurrentPositionIfApplicable() {
        if (_state.value.isLiveRadio) return
        val current = _state.value.currentFile ?: return
        val pos = _state.value.currentPositionMs
        val dur = _state.value.durationMs
        if (pos > 4000 && (dur <= 0 || pos < dur - 3000)) {
            prefsManager?.savePlaybackPosition(current.name, pos)
        } else if (dur > 0 && pos >= dur - 3000) {
            prefsManager?.clearSavedPlaybackPosition(current.name)
        }
    }

    private fun updateNotification() {
        val ctx = appContext ?: return
        val s = _state.value
        val file = s.currentFile ?: return
        PlayerNotificationHelper.showOrUpdateNotification(
            context = ctx,
            title = if (s.isLiveRadio) "Radyo: ${file.name}" else file.name,
            isPlaying = s.isPlaying,
            positionText = if (s.isLiveRadio) "CANLI YAYIN" else s.formattedPosition,
            durationText = if (s.isLiveRadio) s.radioSubtitle.ifBlank { "Canlı" } else s.formattedDuration
        )
    }

    private fun releaseCurrentExoOnly() {
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null
        try { bassBoostEffect?.release() } catch (_: Exception) {}
        bassBoostEffect = null
        try { equalizerEffect?.release() } catch (_: Exception) {}
        equalizerEffect = null
        try {
            activeSurfaceHolder?.let { exoPlayer?.clearVideoSurfaceHolder(it) }
        } catch (_: Exception) {}
        try { exoPlayer?.stop() } catch (_: Exception) {}
        try { exoPlayer?.release() } catch (_: Exception) {}
        exoPlayer = null
    }

    private fun stopInternal() {
        streamResolveJob?.cancel()
        streamResolveJob = null
        progressJob?.cancel()
        progressJob = null
        disableDubbingInternal(restoreVolume = false)
        releaseCurrentExoOnly()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        if (_state.value.isLiveRadio) return
        progressJob = scope.launch {
            var tickCount = 0
            while (true) {
                val player = exoPlayer ?: break
                try {
                    if (player.isPlaying) {
                        val dur = player.duration.takeIf { it > 0 }?.toInt() ?: _state.value.durationMs
                        _state.value = _state.value.copy(
                            isPlaying = true,
                            currentPositionMs = player.currentPosition.coerceAtLeast(0L).toInt(),
                            durationMs = dur
                        )
                        tickCount++
                        if (tickCount % 5 == 0) {
                            saveCurrentPositionIfApplicable()
                            updateMediaSessionState()
                            updateNotification()
                        }
                    }
                } catch (_: Exception) {}
                delay(400)
            }
        }
    }
}
