package com.baverelci.accessgrab.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.PowerManager
import android.view.SurfaceHolder
import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.data.DownloadedMediaFile
import com.baverelci.accessgrab.data.PreferencesManager
import com.baverelci.accessgrab.network.AccessGrabApi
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
import java.io.File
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
    val autoNextCountdownSec: Int? = null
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

object InAppPlayerManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaPlayer: MediaPlayer? = null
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

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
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

    fun attachSurfaceHolder(holder: SurfaceHolder?) {
        activeSurfaceHolder = holder
        try {
            if (!_state.value.isLiveRadio && _state.value.currentFile?.isAudio == false) {
                mediaPlayer?.setDisplay(holder)
            }
        } catch (_: Exception) {}
    }

    fun detachSurfaceHolder(holder: SurfaceHolder?) {
        if (activeSurfaceHolder == holder) {
            activeSurfaceHolder = null
            try {
                mediaPlayer?.setDisplay(null)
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
                mediaPlayer?.isLooping = next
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
        mediaPlayer?.let { applyAudioEffectsToPlayer(it, _state.value.volumeBoostPercent, nextProfile) }
        return nextProfile
    }

    fun pauseIfPlaying() {
        cancelAutoNextCountdown()
        if (_state.value.isPlaying) {
            pausedByAudioFocus = false
            pauseInternal()
        }
    }

    /**
     * #12 & #20 — AccessGrab Canlı Radyo Oynatıcı:
     * Ulusal, yerel ve dünya radyo istasyonlarını ekran kapalıyken bile kesintisiz çalar.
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

        val proxyStreamUrl = AccessGrabApi.buildRadioStreamUrl(station.streamUrl)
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

        try {
            val mp = MediaPlayer().apply {
                try {
                    setWakeMode(context.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                } catch (_: Exception) {}
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(proxyStreamUrl)
                setOnPreparedListener { player ->
                    applyAudioEffectsToPlayer(player, _state.value.volumeBoostPercent, _state.value.soundProfile)
                    player.start()
                    _state.value = _state.value.copy(
                        isBuffering = false,
                        isPlaying = true
                    )
                    refreshQueueFlags()
                    updateNotification()
                    startProgressTicker()
                }
                setOnErrorListener { _, what, extra ->
                    AppLogger.log("RADIO_ERR", "Radyo yayını açılamadı: ${station.name} (what=$what, extra=$extra)")
                    stop()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            AppLogger.log("RADIO_START", "Canlı radyo başlatıldı: ${station.name}")
        } catch (e: Exception) {
            AppLogger.log("RADIO_ERR", "Canlı radyo hatası: ${station.name}", e)
            stop()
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
        val currentTitle = currentState.currentFile?.name
        if (currentState.isRemotePreview && ctx != null && !remoteUrl.isNullOrBlank() && !currentTitle.isNullOrBlank()) {
            val pos = currentState.currentPositionMs
            if (pos > 1000) {
                prefsManager?.savePlaybackPosition(currentTitle, pos)
            }
            playRemotePreviewInternal(
                title = currentTitle,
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
        val streamUrl = AccessGrabApi.buildPreviewUrl(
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

        try {
            val mp = MediaPlayer().apply {
                try {
                    setWakeMode(context.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                } catch (_: Exception) {}
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(if (isSoundCloudAudio) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_MOVIE)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                isLooping = currentRepeat
                setDataSource(streamUrl)
                if (!isSoundCloudAudio) {
                    activeSurfaceHolder?.let { holder ->
                        try { setDisplay(holder) } catch (_: Exception) {}
                    }
                }
                setOnVideoSizeChangedListener { _, w, h ->
                    if (w > 0 && h > 0) {
                        _state.value = _state.value.copy(videoWidth = w, videoHeight = h)
                    }
                }
                setOnPreparedListener { player ->
                    if (!isSoundCloudAudio) {
                        activeSurfaceHolder?.let { holder ->
                            try { player.setDisplay(holder) } catch (_: Exception) {}
                        }
                    }
                    applyAudioEffectsToPlayer(player, _state.value.volumeBoostPercent, _state.value.soundProfile)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        try {
                            player.playbackParams = PlaybackParams().setSpeed(_state.value.playbackSpeed)
                        } catch (_: Exception) {}
                    }
                    val totalDur = player.duration.coerceAtLeast(0)
                    val targetSeek = if (overridePositionMs != null && overridePositionMs > 1000 && (totalDur <= 0 || overridePositionMs < totalDur - 1500)) {
                        overridePositionMs
                    } else if (savedPos > 4000 && (totalDur <= 0 || savedPos < totalDur - 3000)) {
                        savedPos
                    } else 0
                    if (targetSeek > 0) {
                        try { player.seekTo(targetSeek) } catch (_: Exception) {}
                    }
                    player.start()
                    _state.value = _state.value.copy(
                        isBuffering = false,
                        isPlaying = true,
                        currentPositionMs = player.currentPosition.coerceAtLeast(0),
                        durationMs = totalDur,
                        videoWidth = player.videoWidth.coerceAtLeast(0),
                        videoHeight = player.videoHeight.coerceAtLeast(0)
                    )
                    refreshQueueFlags()
                    updateNotification()
                    startProgressTicker()
                }
                setOnCompletionListener {
                    if (_state.value.isRepeatOne) {
                        restartFromBeginning()
                    } else {
                        prefsManager?.clearSavedPlaybackPosition(title)
                        onTrackFinished()
                    }
                }
                setOnErrorListener { _, what, extra ->
                    AppLogger.log("PREVIEW_ERR", "Canlı video oynatma hatası: what=$what, extra=$extra ($title)")
                    stop()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            AppLogger.log("PREVIEW_START", "Canlı video oynatıcı başlatıldı: $title")
        } catch (e: Exception) {
            AppLogger.log("PREVIEW_ERR", "Canlı video oynatıcı açılamadı: $title", e)
            stop()
        }
        return savedPos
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

        try {
            val mp = MediaPlayer().apply {
                appContext?.let { ctx ->
                    try {
                        setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
                    } catch (_: Exception) {}
                }
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(if (target.isAudio) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_MOVIE)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                isLooping = currentRepeat
                setDataSource(target.file.absolutePath)
                if (!target.isAudio) {
                    activeSurfaceHolder?.let { holder ->
                        try { setDisplay(holder) } catch (_: Exception) {}
                    }
                }
                setOnVideoSizeChangedListener { _, width, height ->
                    _state.value = _state.value.copy(
                        videoWidth = width,
                        videoHeight = height
                    )
                }
                setOnPreparedListener { player ->
                    if (!target.isAudio) {
                        activeSurfaceHolder?.let { holder ->
                            try { player.setDisplay(holder) } catch (_: Exception) {}
                        }
                    }
                    applyAudioEffectsToPlayer(player, _state.value.volumeBoostPercent, _state.value.soundProfile)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        try {
                            player.playbackParams = PlaybackParams().setSpeed(currentSpeed)
                        } catch (_: Exception) {}
                    }
                    val totalDur = player.duration.coerceAtLeast(0)
                    val resumeTarget = if (savedPos in 5001 until (totalDur - 3000).coerceAtLeast(5002)) {
                        player.seekTo(savedPos)
                        savedPos
                    } else {
                        0
                    }
                    player.start()
                    _state.value = _state.value.copy(
                        currentFile = target,
                        isPlaying = true,
                        currentPositionMs = resumeTarget,
                        durationMs = totalDur,
                        playbackSpeed = currentSpeed,
                        videoWidth = player.videoWidth,
                        videoHeight = player.videoHeight
                    )
                    refreshQueueFlags()
                    updateNotification()
                    startProgressTicker()
                }
                setOnCompletionListener {
                    if (_state.value.isRepeatOne) {
                        restartFromBeginning()
                    } else {
                        prefsManager?.clearSavedPlaybackPosition(target.name)
                        onTrackFinished()
                    }
                }
                setOnErrorListener { _, what, extra ->
                    AppLogger.log("PLAYER_ERR", "MediaPlayer hatası: what=$what, extra=$extra (${target.name})")
                    stop()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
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
        refreshQueueFlags()
        val s = _state.value
        val dur = s.durationMs
        _state.value = s.copy(
            isPlaying = false,
            currentPositionMs = dur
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
        mediaPlayer?.let { applyAudioEffectsToPlayer(it, nextBoost, _state.value.soundProfile) }
        return nextBoost
    }

    /**
     * #8 — Donanımsal Ses Güçlendirici (LoudnessEnhancer) + Bas Güçlendirici (BassBoost) + Ekolayzır (Equalizer)
     */
    private fun applyAudioEffectsToPlayer(player: MediaPlayer, boostPercent: Int, profile: SoundProfile) {
        val sessionId = try { player.audioSessionId } catch (_: Exception) { 0 }
        if (sessionId <= 0) return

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
                    val centerHz = eq.getCenterFreq(bandIdx) / 1000 // milliHertz -> Hz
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
        val mp = mediaPlayer
        if (mp != null) {
            try {
                mp.seekTo(0)
                if (!mp.isPlaying) mp.start()
                _state.value = _state.value.copy(currentPositionMs = 0, isPlaying = true)
                updateMediaSessionState()
                updateNotification()
                startProgressTicker()
            } catch (_: Exception) {}
        }
    }

    fun togglePlayPause(): Boolean {
        cancelAutoNextCountdown()
        val mp = mediaPlayer ?: return false
        return if (mp.isPlaying) {
            pausedByAudioFocus = false
            pauseInternal()
            false
        } else {
            requestAudioFocus()
            if (!_state.value.isLiveRadio && _state.value.durationMs > 0 && _state.value.currentPositionMs >= _state.value.durationMs - 800) {
                try { mp.seekTo(0) } catch (_: Exception) {}
            }
            resumeInternal()
            true
        }
    }

    private fun pauseInternal() {
        val mp = mediaPlayer ?: return
        try {
            if (mp.isPlaying) mp.pause()
            val pos = if (_state.value.isLiveRadio) 0 else mp.currentPosition.coerceAtLeast(0)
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
        val mp = mediaPlayer ?: return
        try {
            mp.start()
            if (!_state.value.isLiveRadio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    mp.playbackParams = PlaybackParams().setSpeed(_state.value.playbackSpeed)
                } catch (_: Exception) {}
            }
            _state.value = _state.value.copy(isPlaying = true)
            updateMediaSessionState()
            updateNotification()
            startProgressTicker()
        } catch (_: Exception) {}
    }

    fun seekBy(deltaMs: Int) {
        if (_state.value.isLiveRadio) return
        cancelAutoNextCountdown()
        val mp = mediaPlayer ?: return
        try {
            val dur = mp.duration.coerceAtLeast(0)
            val newPos = (mp.currentPosition + deltaMs).coerceIn(0, dur)
            mp.seekTo(newPos)
            _state.value = _state.value.copy(currentPositionMs = newPos)
            saveCurrentPositionIfApplicable()
            updateMediaSessionState()
            updateNotification()
        } catch (_: Exception) {}
    }

    fun seekToMs(targetMs: Int) {
        if (_state.value.isLiveRadio) return
        cancelAutoNextCountdown()
        val mp = mediaPlayer ?: return
        try {
            val dur = mp.duration.coerceAtLeast(0)
            val clamped = if (dur > 0) targetMs.coerceIn(0, dur) else targetMs.coerceAtLeast(0)
            mp.seekTo(clamped)
            if (!mp.isPlaying) mp.start()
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

        val mp = mediaPlayer
        if (mp != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val wasPlaying = mp.isPlaying
                mp.playbackParams = PlaybackParams().setSpeed(nextSpeed)
                if (!wasPlaying) {
                    mp.pause()
                }
            } catch (_: Exception) {}
        }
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
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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

    private fun stopInternal() {
        progressJob?.cancel()
        progressJob = null
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null
        try { bassBoostEffect?.release() } catch (_: Exception) {}
        bassBoostEffect = null
        try { equalizerEffect?.release() } catch (_: Exception) {}
        equalizerEffect = null
        try { mediaPlayer?.setDisplay(null) } catch (_: Exception) {}
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        if (_state.value.isLiveRadio) return
        progressJob = scope.launch {
            var tickCount = 0
            while (true) {
                val mp = mediaPlayer ?: break
                try {
                    if (mp.isPlaying) {
                        _state.value = _state.value.copy(
                            isPlaying = true,
                            currentPositionMs = mp.currentPosition.coerceAtLeast(0),
                            durationMs = mp.duration.coerceAtLeast(0)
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
