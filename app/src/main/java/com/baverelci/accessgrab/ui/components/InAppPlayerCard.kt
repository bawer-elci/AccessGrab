package com.baverelci.accessgrab.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.baverelci.accessgrab.accessibility.AccessibilityHelper
import com.baverelci.accessgrab.player.InAppPlayerManager
import com.baverelci.accessgrab.player.PlayerState
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun InAppPlayerCard(
    playerState: PlayerState,
    onTogglePlayPause: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onRestartFromBeginning: (() -> Unit)? = null,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleVolumeBoost: (() -> Unit)? = null,
    onToggleFullscreen: (() -> Unit)? = null,
    onToggleHdQuality: (() -> Unit)? = null,
    onSkipAutoNextNow: (() -> Unit)? = null,
    onCancelAutoNext: (() -> Unit)? = null,
    onClip30SecRingtone: (() -> Unit)? = null,
    onDownloadRemoteMp4: ((title: String, url: String) -> Unit)? = null,
    onDownloadRemoteMp3: ((title: String, url: String) -> Unit)? = null,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val file = playerState.currentFile ?: return
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }

    val headerFocusRequester = remember { FocusRequester() }
    val autoNextFocusRequester = remember { FocusRequester() }
    var showFullscreenControls by remember { mutableStateOf(true) }

    val isFullscreen = playerState.isFullscreen && !file.isAudio

    // YouTube tarzı Tam Ekran (Fullscreen) ekran döndürme ve sistem çubuğu yönetimi
    DisposableEffect(isFullscreen, playerState.videoWidth, playerState.videoHeight) {
        val window = activity?.window
        if (isFullscreen && activity != null && window != null) {
            val isVerticalVideo = playerState.videoHeight > playerState.videoWidth && playerState.videoWidth > 0
            activity.requestedOrientation = if (isVerticalVideo) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else if (activity != null && window != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (activity != null && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Yeni bir medya açıldığında veya Tam Ekran değiştirildiğinde TalkBack odağını başlığa güvenle taşı
    LaunchedEffect(file.name, isFullscreen) {
        showFullscreenControls = true
        delay(180)
        try {
            headerFocusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    // 5 Saniyelik Otomatik Sonraki Videoya Geçiş sayacı başladığında TalkBack ile seslendir ve odağı taşı
    val countdownSec = playerState.autoNextCountdownSec
    LaunchedEffect(countdownSec != null) {
        if (countdownSec != null) {
            val nxt = playerState.nextTitle ?: "Sıradaki medya"
            AccessibilityHelper.announce(
                view,
                "Video bitti. 5 saniye içinde sıradaki videoya geçiliyor: $nxt"
            )
            delay(150)
            try {
                autoNextFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    val statusText = when {
        countdownSec != null -> "${countdownSec} sn sonra sıradakine geçiliyor"
        playerState.isBuffering -> "HD Video Açılıyor…"
        playerState.isPlaying -> "Oynatılıyor"
        else -> "Duraklatıldı"
    }
    val progressFraction = if (playerState.durationMs > 0) {
        (playerState.currentPositionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val videoRatio = if (playerState.videoWidth > 0 && playerState.videoHeight > 0) {
        (playerState.videoWidth.toFloat() / playerState.videoHeight.toFloat()).coerceIn(0.56f, 2.3f)
    } else {
        16f / 9f
    }

    val queueBadge = if (playerState.queuePositionText.isNotBlank()) " (${playerState.queuePositionText})" else ""
    val modeTitle = when {
        playerState.isRemotePreview && file.isAudio -> "Canlı Ses Oynatıcı$queueBadge"
        playerState.isRemotePreview -> "${playerState.qualityLabel} Video Oynatıcı$queueBadge"
        file.isAudio -> "MP3 Ses Oynatıcı$queueBadge"
        else -> "MP4 Video Oynatıcı$queueBadge"
    }

    // ÖNEMLİ ERİŞİLEBİLİRLİK KURALI: Başlık ve buton açıklamaları saniye sayacıyla (400ms) değişmez;
    // böylece TalkBack odağı asla zıplamaz veya susmaz!
    val stableHeaderDesc = "$modeTitle, $statusText: ${file.name}. " +
        "Hız: ${playerState.formattedSpeed}, Ses: ${playerState.formattedBoost}."

    Dialog(
        onDismissRequest = {
            if (isFullscreen && onToggleFullscreen != null) {
                onToggleFullscreen()
            } else {
                onStop()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = !isFullscreen
        )
    ) {
        // Tam ekrandayken telefonun Geri tuşuna basılırsa videoyu kapatmak yerine Tam Ekrandan çıkar (YouTube davranışı)
        BackHandler(enabled = isFullscreen && onToggleFullscreen != null) {
            onToggleFullscreen?.invoke()
        }

        Card(
            shape = if (isFullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isFullscreen) Color.Black else MaterialTheme.colorScheme.surface
            ),
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            }
        ) {
            // Tekil SurfaceView bileşeni: Normal ve Tam Ekran arasında Surface kaybolmadan kesintisiz geçiş sağlar
            @Composable
            fun VideoSurfaceBox(boxModifier: Modifier) {
                Box(
                    modifier = boxModifier
                        .background(Color.Black)
                        .clickable {
                            if (isFullscreen) {
                                showFullscreenControls = !showFullscreenControls
                            } else {
                                onTogglePlayPause()
                            }
                        }
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                keepScreenOn = true
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        InAppPlayerManager.attachSurfaceHolder(holder)
                                    }

                                    override fun surfaceChanged(
                                        holder: SurfaceHolder,
                                        format: Int,
                                        width: Int,
                                        height: Int
                                    ) {
                                        InAppPlayerManager.attachSurfaceHolder(holder)
                                    }

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        InAppPlayerManager.detachSurfaceHolder(holder)
                                    }
                                })
                            }
                        },
                        modifier = if (isFullscreen) {
                            Modifier
                                .fillMaxHeight()
                                .aspectRatio(videoRatio, matchHeightConstraintsFirst = true)
                        } else {
                            Modifier.fillMaxWidth()
                        }
                    )
                    if (playerState.isBuffering) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }

            // 5 Saniyelik Otomatik Sonraki Videoya Geçiş Bilgi Kartı
            @Composable
            fun AutoNextBanner() {
                if (countdownSec != null) {
                    val nxtName = playerState.nextTitle ?: "Sıradaki Video"
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(autoNextFocusRequester)
                            .focusable()
                            .semantics {
                                this.heading()
                                this.contentDescription = "Video bitti. $countdownSec saniye içinde sıradaki videoya geçiliyor: $nxtName"
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Sıradaki Videoya Geçiliyor ($countdownSec sn)…",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = nxtName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (onSkipAutoNextNow != null) {
                                    AccessibleButton(
                                        text = "Hemen Geç",
                                        contentDesc = "Beklemeden hemen sıradaki videoya geç: $nxtName",
                                        icon = Icons.Default.SkipNext,
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.weight(1f),
                                        onClick = onSkipAutoNextNow
                                    )
                                }
                                if (onCancelAutoNext != null) {
                                    AccessibleButton(
                                        text = "İptal Et",
                                        contentDesc = "Otomatik sonraki videoya geçişi iptal et",
                                        icon = Icons.Default.Close,
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        onClick = onCancelAutoNext
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isFullscreen) {
                // =========================================================================
                // YOUTUBE TARZI TAM EKRAN (FULLSCREEN) GÖRÜNÜMÜ — %100 TALKBACK UYUMLU
                // =========================================================================
                Box(modifier = Modifier.fillMaxSize()) {
                    VideoSurfaceBox(boxModifier = Modifier.fillMaxSize())

                    if (showFullscreenControls || countdownSec != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.42f))
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Üst Bar: Video Başlığı ve Tam Ekrandan Çık / Kapat
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${file.name}$queueBadge",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp)
                                        .focusRequester(headerFocusRequester)
                                        .focusable()
                                        .semantics {
                                            this.heading()
                                            this.contentDescription = "Tam Ekran Video: ${file.name}$queueBadge"
                                        }
                                )
                                if (onToggleFullscreen != null) {
                                    AccessibleButton(
                                        text = "Tam Ekrandan Çık",
                                        contentDesc = "Tam ekrandan çık ve normal oynatıcı penceresine dön",
                                        icon = Icons.Default.FullscreenExit,
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        fullWidth = false,
                                        onClick = onToggleFullscreen
                                    )
                                }
                            }

                            // Ortada varsa 5 sn otomatik geçiş bildirimi
                            AutoNextBanner()

                            // Alt Bar: Süre + Önceki / 10sn Geri / Duraklat-Oynat / 10sn İleri / Sonraki
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LinearProgressIndicator(
                                    progress = { progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color.White.copy(alpha = 0.3f),
                                    strokeCap = StrokeCap.Round
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics(mergeDescendants = true) {
                                            this.contentDescription = "Süre: ${playerState.formattedPosition} / ${playerState.formattedDuration}"
                                        },
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${playerState.formattedPosition} / ${playerState.formattedDuration}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "${playerState.qualityLabel} • ${playerState.formattedSpeed}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AccessibleButton(
                                        text = "Önceki",
                                        contentDesc = "Önceki videoya geç",
                                        icon = Icons.Default.SkipPrevious,
                                        containerColor = Color.DarkGray,
                                        contentColor = Color.White,
                                        modifier = Modifier.weight(1f),
                                        enabled = playerState.hasPrevious,
                                        onClick = onPrevious
                                    )
                                    AccessibleButton(
                                        text = "-10 Sn",
                                        contentDesc = "10 saniye geri sar",
                                        icon = Icons.Default.Replay10,
                                        containerColor = Color.DarkGray,
                                        contentColor = Color.White,
                                        modifier = Modifier.weight(1f),
                                        enabled = !playerState.isBuffering,
                                        onClick = onSeekBackward
                                    )
                                    AccessibleButton(
                                        text = if (playerState.isPlaying) "Duraklat" else "Oynat",
                                        contentDesc = if (playerState.isPlaying) "Videoyu duraklat" else "Videoyu oynat",
                                        icon = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.weight(1.2f),
                                        enabled = !playerState.isBuffering,
                                        onClick = onTogglePlayPause
                                    )
                                    AccessibleButton(
                                        text = "+10 Sn",
                                        contentDesc = "10 saniye ileri sar",
                                        icon = Icons.Default.Forward10,
                                        containerColor = Color.DarkGray,
                                        contentColor = Color.White,
                                        modifier = Modifier.weight(1f),
                                        enabled = !playerState.isBuffering,
                                        onClick = onSeekForward
                                    )
                                    AccessibleButton(
                                        text = "Sonraki",
                                        contentDesc = if (!playerState.nextTitle.isNullOrBlank()) "Sonraki videoya geç: ${playerState.nextTitle}" else "Sonraki videoya geç",
                                        icon = Icons.Default.SkipNext,
                                        containerColor = Color.DarkGray,
                                        contentColor = Color.White,
                                        modifier = Modifier.weight(1f),
                                        enabled = playerState.hasNext,
                                        onClick = onNext
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // =========================================================================
                // STANDART PENCERE GÖRÜNÜMÜ (HD Video + Tam Ekran + Önceki/Sonraki + İndir)
                // =========================================================================
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    // 1. Başlık ve Durum Özeti (Kararlı TalkBack odağı ve Eylemler menüsü)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(headerFocusRequester)
                            .focusable()
                            .clickable(onClick = onTogglePlayPause)
                            .semantics {
                                this.heading()
                                this.role = Role.Button
                                this.contentDescription = stableHeaderDesc
                                val actions = mutableListOf(
                                    CustomAccessibilityAction(if (playerState.isPlaying) "Duraklat" else "Oynat") {
                                        onTogglePlayPause()
                                        true
                                    }
                                )
                                if (playerState.hasNext) {
                                    actions.add(
                                        CustomAccessibilityAction("Sonraki Videoya Geç") {
                                            onNext()
                                            true
                                        }
                                    )
                                }
                                if (playerState.hasPrevious) {
                                    actions.add(
                                        CustomAccessibilityAction("Önceki Videoya Geç") {
                                            onPrevious()
                                            true
                                        }
                                    )
                                }
                                if (!file.isAudio && onToggleFullscreen != null) {
                                    actions.add(
                                        CustomAccessibilityAction("Tam Ekrana Geç") {
                                            onToggleFullscreen()
                                            true
                                        }
                                    )
                                }
                                actions.add(
                                    CustomAccessibilityAction("10 Saniye İleri Sar") {
                                        onSeekForward()
                                        true
                                    }
                                )
                                actions.add(
                                    CustomAccessibilityAction("10 Saniye Geri Sar") {
                                        onSeekBackward()
                                        true
                                    }
                                )
                                actions.add(
                                    CustomAccessibilityAction("Hızlandır (${playerState.formattedSpeed})") {
                                        onCycleSpeed()
                                        true
                                    }
                                )
                                if (onCycleVolumeBoost != null) {
                                    actions.add(
                                        CustomAccessibilityAction("Sesi Güçlendir (${playerState.formattedBoost})") {
                                            onCycleVolumeBoost()
                                            true
                                        }
                                    )
                                }
                                val remoteUrl = playerState.remoteMediaUrl
                                if (playerState.isRemotePreview && !remoteUrl.isNullOrBlank()) {
                                    if (onDownloadRemoteMp3 != null) {
                                        actions.add(
                                            CustomAccessibilityAction("Sesi İndir (MP3)") {
                                                onDownloadRemoteMp3(file.name, remoteUrl)
                                                true
                                            }
                                        )
                                    }
                                    if (onDownloadRemoteMp4 != null) {
                                        actions.add(
                                            CustomAccessibilityAction("Videoyu İndir (MP4)") {
                                                onDownloadRemoteMp4(file.name, remoteUrl)
                                                true
                                            }
                                        )
                                    }
                                }
                                if (!playerState.isRemotePreview && onClip30SecRingtone != null) {
                                    actions.add(
                                        CustomAccessibilityAction("Bu Saniyeden 30 Saniye Kesip Zil Sesi Yap") {
                                            onClip30SecRingtone()
                                            true
                                        }
                                    )
                                }
                                if (onRestartFromBeginning != null) {
                                    actions.add(
                                        CustomAccessibilityAction("Baştan Başlat") {
                                            onRestartFromBeginning()
                                            true
                                        }
                                    )
                                }
                                actions.add(
                                    CustomAccessibilityAction("Pencereyi Kapat") {
                                        onStop()
                                        true
                                    }
                                )
                                this.customActions = actions
                            }
                    ) {
                        Column(modifier = Modifier.clearAndSetSemantics { }) {
                            Text(
                                text = "$modeTitle • $statusText",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 2. 5 Saniyelik Otomatik Sonraki Videoya Geçiş Kartı (Video bittiğinde görünür)
                    AutoNextBanner()

                    // 3. Görüntü Alanı (HD SurfaceView)
                    if (!file.isAudio) {
                        VideoSurfaceBox(
                            boxModifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(videoRatio)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f))
                                .clearAndSetSemantics { },
                            contentAlignment = Alignment.Center
                        ) {
                            if (playerState.isBuffering) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(42.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Audiotrack,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(48.dp)
                                )
                            }
                        }
                    }

                    // 4. Süre Çubuğu (Yalnızca üzerine gelindiğinde okunan, odak çalmayan semantik yapı)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {
                                this.contentDescription = "Geçen süre: ${playerState.formattedPosition}, Toplam süre: ${playerState.formattedDuration}"
                            }
                    ) {
                        if (playerState.isBuffering) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clearAndSetSemantics { },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                strokeCap = StrokeCap.Round
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clearAndSetSemantics { },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clearAndSetSemantics { },
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = playerState.formattedPosition,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${playerState.formattedSpeed} • ${playerState.formattedBoost}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = playerState.formattedDuration,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // 5. YouTube Tarzı Ana Kontroller: Önceki Video | Duraklat / Oynat | Sonraki Video
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibleButton(
                            text = "Önceki",
                            contentDesc = "Önceki videoya geç",
                            icon = Icons.Default.SkipPrevious,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(0.9f),
                            enabled = playerState.hasPrevious,
                            onClick = onPrevious
                        )

                        AccessibleButton(
                            text = if (playerState.isPlaying) "Duraklat" else "Oynat",
                            contentDesc = if (playerState.isPlaying) "Medyayı duraklat" else "Medyayı oynat",
                            icon = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1.25f),
                            enabled = !playerState.isBuffering,
                            onClick = onTogglePlayPause
                        )

                        AccessibleButton(
                            text = "Sonraki",
                            contentDesc = if (!playerState.nextTitle.isNullOrBlank()) "Sonraki videoya geç: ${playerState.nextTitle}" else "Sonraki videoya geç",
                            icon = Icons.Default.SkipNext,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(0.9f),
                            enabled = playerState.hasNext,
                            onClick = onNext
                        )
                    }

                    // 6. 10 Sn Geri | 10 Sn İleri | Tam Ekrana Geç
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibleButton(
                            text = "10 Sn Geri",
                            contentDesc = "10 saniye geri sar",
                            icon = Icons.Default.Replay10,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            enabled = !playerState.isBuffering,
                            onClick = onSeekBackward
                        )

                        AccessibleButton(
                            text = "10 Sn İleri",
                            contentDesc = "10 saniye ileri sar",
                            icon = Icons.Default.Forward10,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            enabled = !playerState.isBuffering,
                            onClick = onSeekForward
                        )
                    }

                    // Tam Ekrana Geç ve HD Kalite Seçimi Satırı
                    if (!file.isAudio && onToggleFullscreen != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccessibleButton(
                                text = "Tam Ekrana Geç",
                                contentDesc = "Videoyu YouTube gibi tam ekranda aç",
                                icon = Icons.Default.Fullscreen,
                                containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1.25f),
                                onClick = onToggleFullscreen
                            )

                            if (playerState.isRemotePreview && onToggleHdQuality != null) {
                                AccessibleButton(
                                    text = playerState.qualityLabel,
                                    contentDesc = "Video görüntü kalitesini değiştir. Şu an: ${playerState.qualityLabel}",
                                    icon = Icons.Default.Hd,
                                    containerColor = if (playerState.isHdQuality) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (playerState.isHdQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(0.95f),
                                    onClick = onToggleHdQuality
                                )
                            }
                        }
                    }

                    // 7. Canlı Video Penceresinin İçinden Doğrudan İndir Butonları (Arama listesini kaybetmeden!)
                    val remoteUrl = playerState.remoteMediaUrl
                    if (playerState.isRemotePreview && !remoteUrl.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (onDownloadRemoteMp3 != null) {
                                AccessibleButton(
                                    text = "MP3 İndir",
                                    contentDesc = "${file.name} medyasını MP3 ses olarak indir",
                                    icon = Icons.Default.Download,
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onDownloadRemoteMp3(file.name, remoteUrl) }
                                )
                            }
                            if (onDownloadRemoteMp4 != null) {
                                AccessibleButton(
                                    text = "MP4 Video İndir",
                                    contentDesc = "${file.name} videosunu HD MP4 olarak indir",
                                    icon = Icons.Default.VideoLibrary,
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onDownloadRemoteMp4(file.name, remoteUrl) }
                                )
                            }
                        }
                    }

                    // 8. Hızlandır ve %200 Ses Güçlendirici Satırı
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccessibleButton(
                            text = "Hız (${playerState.formattedSpeed})",
                            contentDesc = "Oynatma hızını değiştir. Şu anki hız: ${playerState.formattedSpeed}",
                            icon = Icons.Default.Speed,
                            containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                            contentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                            onClick = onCycleSpeed
                        )

                        if (onCycleVolumeBoost != null) {
                            AccessibleButton(
                                text = "Ses (%${playerState.volumeBoostPercent})",
                                contentDesc = "Sesi güçlendir. Şu anki seviye: ${playerState.formattedBoost}",
                                icon = Icons.Default.VolumeUp,
                                containerColor = if (playerState.volumeBoostPercent > 100) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (playerState.volumeBoostPercent > 100) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                onClick = onCycleVolumeBoost
                            )
                        }
                    }

                    // 9. Kütüphane İçi Ek Kontroller (30 Sn Zil Sesi Kesici & Baştan Başlat)
                    if (!playerState.isRemotePreview && onClip30SecRingtone != null) {
                        AccessibleButton(
                            text = "Bu Saniyeden 30 Sn Zil Sesi Yap",
                            contentDesc = "Şu an çalan saniyeden itibaren 30 saniyelik bölümü kes ve telefon zil sesi yap",
                            icon = Icons.Default.ContentCut,
                            containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                            contentColor = MaterialTheme.colorScheme.tertiary,
                            onClick = onClip30SecRingtone
                        )
                    }

                    if (onRestartFromBeginning != null) {
                        AccessibleButton(
                            text = "En Baştan Başlat",
                            contentDesc = "Medyayı sıfırıncı saniyeden yeniden başlat",
                            icon = Icons.Default.Replay,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = onRestartFromBeginning
                        )
                    }

                    // 10. Pencereyi Kapat Düğmesi
                    AccessibleButton(
                        text = "Pencereyi Kapat",
                        contentDesc = "Oynatıcı penceresini kapat ve mevcut listeye dön",
                        icon = Icons.Default.Close,
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = onStop
                    )
                }
            }
        }
    }
}
