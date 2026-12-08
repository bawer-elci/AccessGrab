package com.baverelci.accessgrab.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.baverelci.accessgrab.network.SearchResultItem
import kotlinx.coroutines.delay

@Composable
fun SearchResultsCard(
    query: String,
    results: List<SearchResultItem>,
    canLoadMore: Boolean = false,
    isLoadingMore: Boolean = false,
    focusTriggerKey: Int = 0,
    onLoadMore: (() -> Unit)? = null,
    onClearList: (() -> Unit)? = null,
    onPreviewListen: ((SearchResultItem) -> Unit)? = null,
    onSelectResultForQuality: (SearchResultItem) -> Unit,
    onDirectDownload: (item: SearchResultItem, format: String, quality: String) -> Unit,
    onDownloadAllList: ((format: String, quality: String) -> Unit)? = null,
    onReadTranscript: ((SearchResultItem) -> Unit)? = null,
    onReadLyrics: ((SearchResultItem) -> Unit)? = null,
    onSummarizeVideo: ((SearchResultItem) -> Unit)? = null,
    getSavedPositionMs: ((String) -> Int)? = null,
    modifier: Modifier = Modifier
) {
    var selectedMenuResult by remember { mutableStateOf<SearchResultItem?>(null) }
    val headingFocusRequester = remember { FocusRequester() }

    LaunchedEffect(query, focusTriggerKey) {
        if (focusTriggerKey > 0) {
            delay(140)
            try {
                headingFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    if (selectedMenuResult != null) {
        val target = selectedMenuResult!!
        val savedMs = getSavedPositionMs?.invoke(target.title) ?: 0
        AlertDialog(
            onDismissRequest = { selectedMenuResult = null },
            title = {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${target.author} • Süre: ${target.durationFormatted}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                    )
                    if (onPreviewListen != null) {
                        AccessibleButton(
                            text = if (savedMs > 4000) "Kaldığım Yerden HD Oynat" else "HD Oynatıcıda Aç (Çal / İzle)",
                            contentDesc = "${target.title} videosunu HD oynatıcı penceresinde aç",
                            icon = Icons.Default.PlayArrow,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            onClick = {
                                val item = target
                                selectedMenuResult = null
                                onPreviewListen(item)
                            }
                        )
                    }
                    AccessibleButton(
                        text = "MP3 Ses İndir (192 kbps)",
                        contentDesc = "${target.title} medyasını 192 kbps MP3 ses olarak indir",
                        icon = Icons.Default.Audiotrack,
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                        onClick = {
                            val item = target
                            selectedMenuResult = null
                            onDirectDownload(item, "mp3", "192")
                        }
                    )
                    AccessibleButton(
                        text = "MP3 Ses İndir (320 kbps Yüksek)",
                        contentDesc = "${target.title} medyasını 320 kbps yüksek kalite MP3 ses olarak indir",
                        icon = Icons.Default.Audiotrack,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val item = target
                            selectedMenuResult = null
                            onDirectDownload(item, "mp3", "320")
                        }
                    )
                    AccessibleButton(
                        text = "MP4 Video İndir (720p HD)",
                        contentDesc = "${target.title} medyasını 720p HD MP4 video olarak indir",
                        icon = Icons.Default.VideoLibrary,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        onClick = {
                            val item = target
                            selectedMenuResult = null
                            onDirectDownload(item, "mp4", "720")
                        }
                    )
                    AccessibleButton(
                        text = "MP4 Video İndir (1080p Tam HD)",
                        contentDesc = "${target.title} medyasını 1080p Tam HD MP4 video olarak indir",
                        icon = Icons.Default.VideoLibrary,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val item = target
                            selectedMenuResult = null
                            onDirectDownload(item, "mp4", "1080")
                        }
                    )
                    if (onReadLyrics != null) {
                        AccessibleButton(
                            text = "Şarkı Sözlerini Oku",
                            contentDesc = "${target.title} için şarkı sözlerini bilgi kartında oku",
                            icon = Icons.Default.Lyrics,
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            contentColor = MaterialTheme.colorScheme.primary,
                            onClick = {
                                val item = target
                                selectedMenuResult = null
                                onReadLyrics(item)
                            }
                        )
                    }
                    if (onSummarizeVideo != null) {
                        AccessibleButton(
                            text = "Videonun Kısa Özetini Çıkar",
                            contentDesc = "${target.title} videosunun akıllı kısa özetini maddeler halinde çıkar",
                            icon = Icons.Default.Description,
                            containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                            contentColor = MaterialTheme.colorScheme.secondary,
                            onClick = {
                                val item = target
                                selectedMenuResult = null
                                onSummarizeVideo(item)
                            }
                        )
                    }
                    if (onReadTranscript != null) {
                        AccessibleButton(
                            text = "Konuşma Metnini / Altyazıyı Oku",
                            contentDesc = "${target.title} videosunun konuşma metnini ve altyazısını bilgi kartında oku",
                            icon = Icons.Default.Subtitles,
                            containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                            contentColor = MaterialTheme.colorScheme.tertiary,
                            onClick = {
                                val item = target
                                selectedMenuResult = null
                                onReadTranscript(item)
                            }
                        )
                    }
                    AccessibleButton(
                        text = "Detaylı Kalite Seçimi Aç",
                        contentDesc = "Tüm çözünürlük ve kalite seçeneklerini ekranda aç",
                        icon = Icons.Default.Tune,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val item = target
                            selectedMenuResult = null
                            onSelectResultForQuality(item)
                        }
                    )
                }
            },
            confirmButton = {
                AccessibleButton(
                    text = "Kapat",
                    contentDesc = "Seçenekler menüsünü kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = { selectedMenuResult = null }
                )
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "\"$query\" Sonuçları (${results.size})",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(headingFocusRequester)
                    .focusable()
                    .semantics {
                        heading()
                        contentDescription = "$query arama sonuçları, toplam ${results.size} medya listelendi. Üzerine çift dokunarak doğrudan çalabilir, Eylemler menüsünden veya yanındaki menüden MP3 ya da MP4 indirebilirsiniz."
                    }
            )

            if (onClearList != null) {
                IconButton(
                    onClick = onClearList,
                    modifier = Modifier.semantics {
                        this.contentDescription = "Arama sonuç listesini kapat"
                        this.role = Role.Button
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                    )
                }
            }
        }

        // Oynatma Listesi (Playlist) veya Çoklu Sonuç Toplu İndirme Butonları
        if (onDownloadAllList != null && results.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccessibleButton(
                    text = "Tümünü MP3 İndir (${results.size})",
                    contentDesc = "Listedeki toplam ${results.size} adet medyayı sırayla MP3 ses olarak indir",
                    icon = Icons.Default.PlaylistAddCheck,
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                    contentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                    onClick = { onDownloadAllList("mp3", "192") }
                )

                AccessibleButton(
                    text = "Tümünü MP4 İndir (${results.size})",
                    contentDesc = "Listedeki toplam ${results.size} adet medyayı sırayla MP4 video olarak indir",
                    icon = Icons.Default.VideoLibrary,
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    onClick = { onDownloadAllList("mp4", "720") }
                )
            }
        }

        results.forEachIndexed { index, item ->
            val savedMs = getSavedPositionMs?.invoke(item.title) ?: 0
            val resumeText = if (savedMs > 4000) {
                val mins = (savedMs / 1000) / 60
                val secs = (savedMs / 1000) % 60
                " • Kaldığınız yer: ${String.format("%02d:%02d", mins, secs)}"
            } else ""
            val summary = "${index + 1}. ${item.title}. Kanal: ${item.author}. Süre: ${item.durationFormatted}$resumeText. Çalmak ve izlemek için çift dokunun, MP3 veya video indirmek için Eylemler menüsünü kullanın."

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    if (onPreviewListen != null) {
                                        onPreviewListen(item)
                                    } else {
                                        onSelectResultForQuality(item)
                                    }
                                }
                                .semantics {
                                    this.contentDescription = summary
                                    this.role = Role.Button
                                    val actions = mutableListOf<CustomAccessibilityAction>()
                                    if (onPreviewListen != null) {
                                        actions.add(
                                            CustomAccessibilityAction(
                                                if (savedMs > 4000) "Kaldığım Yerden HD Oynat" else "HD Oynat (Çal / İzle)"
                                            ) {
                                                onPreviewListen(item)
                                                true
                                            }
                                        )
                                    }
                                    actions.add(
                                        CustomAccessibilityAction("MP3 Ses İndir (192 kbps)") {
                                            onDirectDownload(item, "mp3", "192")
                                            true
                                        }
                                    )
                                    actions.add(
                                        CustomAccessibilityAction("MP4 Video İndir (720p HD)") {
                                            onDirectDownload(item, "mp4", "720")
                                            true
                                        }
                                    )
                                    actions.add(
                                        CustomAccessibilityAction("MP3 Ses İndir (320 kbps Yüksek)") {
                                            onDirectDownload(item, "mp3", "320")
                                            true
                                        }
                                    )
                                    actions.add(
                                        CustomAccessibilityAction("MP4 Video İndir (1080p Tam HD)") {
                                            onDirectDownload(item, "mp4", "1080")
                                            true
                                        }
                                    )
                                    if (onReadLyrics != null) {
                                        actions.add(
                                            CustomAccessibilityAction("Şarkı Sözlerini Oku") {
                                                onReadLyrics(item)
                                                true
                                            }
                                        )
                                    }
                                    if (onSummarizeVideo != null) {
                                        actions.add(
                                            CustomAccessibilityAction("Videonun Kısa Özetini Çıkar") {
                                                onSummarizeVideo(item)
                                                true
                                            }
                                        )
                                    }
                                    if (onReadTranscript != null) {
                                        actions.add(
                                            CustomAccessibilityAction("Konuşma Metnini / Altyazıyı Oku") {
                                                onReadTranscript(item)
                                                true
                                            }
                                        )
                                    }
                                    actions.add(
                                        CustomAccessibilityAction("Diğer Seçenekler Menüsü") {
                                            selectedMenuResult = item
                                            true
                                        }
                                    )
                                    actions.add(
                                        CustomAccessibilityAction("Kalite Seçimi Ekranını Aç") {
                                            onSelectResultForQuality(item)
                                            true
                                        }
                                    )
                                    this.customActions = actions
                                }
                        ) {
                            Column(modifier = Modifier.clearAndSetSemantics { }) {
                                Text(
                                    text = "${index + 1}. ${item.title}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${item.author} • ${item.durationFormatted}$resumeText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        IconButton(
                            onClick = { selectedMenuResult = item },
                            modifier = Modifier.semantics {
                                this.contentDescription = "${item.title} için indirme ve diğer seçenekler"
                                this.role = Role.Button
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Görsel hızlı Çal + MP3 İndir + Video İndir satırı (TalkBack liste taramasını yavaşlatmamak için clearAndSetSemantics;
                    // TalkBack kullanıcıları kart üzerine çift dokunarak çalar ve Eylemler/Seçenekler'den tek dokunuşla indirir)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clearAndSetSemantics { },
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onPreviewListen != null) {
                            FilledTonalButton(
                                onClick = { onPreviewListen(item) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Çal", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        FilledTonalButton(
                            onClick = { onDirectDownload(item, "mp3", "192") },
                            modifier = Modifier.weight(1.1f)
                        ) {
                            Icon(Icons.Default.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("MP3", style = MaterialTheme.typography.labelMedium)
                        }
                        FilledTonalButton(
                            onClick = { onDirectDownload(item, "mp4", "720") },
                            modifier = Modifier.weight(1.1f)
                        ) {
                            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Video", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Daha Fazla Sonuç Getir Butonu
        if (canLoadMore && onLoadMore != null) {
            AccessibleButton(
                text = if (isLoadingMore) "Daha Fazla Sonuç Getiriliyor…" else "Daha Fazla Sonuç Getir",
                contentDesc = "Bu arama için daha fazla sonuç yükle",
                icon = Icons.Default.Add,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.primary,
                enabled = !isLoadingMore,
                onClick = onLoadMore
            )
        }
    }
}
