package com.baverelci.accessgrab.ui.components

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.baverelci.accessgrab.network.RadioStationItem

@Composable
fun AccessGrabRadioDialog(
    stations: List<RadioStationItem>,
    favoriteStations: List<RadioStationItem>,
    selectedCategory: String,
    isLoading: Boolean,
    currentlyPlayingStreamUrl: String?,
    onSelectCategory: (String) -> Unit,
    onSearchStations: (String) -> Unit,
    onPlayStation: (station: RadioStationItem, listContext: List<RadioStationItem>) -> Unit,
    onToggleFavorite: (RadioStationItem) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val categories = remember {
        listOf(
            "favorites" to "Favorilerim",
            "popular" to "Popüler",
            "turku" to "Türkü",
            "arabesk" to "Arabesk",
            "pop" to "Türkçe Pop",
            "haber" to "Haber & Spor",
            "tasavvuf" to "Kur'an & Tasavvuf",
            "nostalji" to "Nostalji & Akustik"
        )
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim() ?: ""
            if (spoken.isNotBlank()) {
                searchQuery = spoken
                focusManager.clearFocus()
                keyboardController?.hide()
                onSearchStations(spoken)
            }
        }
    }

    val displayedStations = if (selectedCategory == "favorites" && searchQuery.isBlank()) {
        favoriteStations
    } else {
        stations
    }
    val favoriteUrls = remember(favoriteStations) { favoriteStations.map { it.streamUrl }.toHashSet() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Başlık
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Radio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "AccessGrab Radyo",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "Ulusal, Yerel İl ve Dünya Radyoları",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.semantics {
                            this.contentDescription = "Radyo penceresini kapat"
                            this.role = Role.Button
                        }
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                }

                // #20 — Yerel İl ve Dünya Radyosu Arama Kutusu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("İl veya Radyo Ara (Batman, Türkü, Kral…)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                if (searchQuery.isNotBlank()) onSearchStations(searchQuery)
                            }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    try {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Dinlemek istediğiniz il veya radyo adını söyleyin…")
                                        }
                                        voiceLauncher.launch(intent)
                                    } catch (_: Exception) {}
                                },
                                modifier = Modifier.semantics {
                                    this.contentDescription = "Sesle radyo ara"
                                }
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )

                    AccessibleButton(
                        text = "Ara",
                        contentDesc = "Yazılan il veya radyo istasyonunu ara",
                        icon = Icons.Default.Search,
                        fullWidth = false,
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            if (searchQuery.isNotBlank()) {
                                onSearchStations(searchQuery)
                            } else {
                                onSelectCategory(selectedCategory)
                            }
                        }
                    )
                }

                // Kategori Çipleri
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { (catKey, catLabel) ->
                        val isSel = selectedCategory == catKey && searchQuery.isBlank()
                        val countSuffix = if (catKey == "favorites") " (${favoriteStations.size})" else ""
                        FilterChip(
                            selected = isSel,
                            onClick = {
                                searchQuery = ""
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                onSelectCategory(catKey)
                            },
                            label = { Text("$catLabel$countSuffix") },
                            modifier = Modifier.semantics {
                                this.role = Role.Tab
                                this.selected = isSel
                                this.contentDescription = "$catLabel$countSuffix kategorisi, ${if (isSel) "seçili" else "seçmek için çift dokunun"}"
                            }
                        )
                    }
                }

                // İstasyon Listesi
                if (isLoading) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Canlı radyo istasyonları getiriliyor…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else if (displayedStations.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (selectedCategory == "favorites" && searchQuery.isBlank()) {
                                "Henüz favori radyo eklemediniz. Herhangi bir radyonun yanındaki yıldız düğmesiyle veya TalkBack Eylemler menüsüyle favorilerinize ekleyebilirsiniz."
                            } else {
                                "Eşleşen radyo istasyonu bulunamadı. Farklı bir şehir veya radyo adı yazıp tekrar arayabilirsiniz."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(displayedStations, key = { it.streamUrl }) { station ->
                            val isPlayingThis = currentlyPlayingStreamUrl == station.streamUrl
                            val isFav = favoriteUrls.contains(station.streamUrl)
                            val playingBadge = if (isPlayingThis) " • Şu an çalıyor" else ""
                            val favBadge = if (isFav) " • Favori" else ""

                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isPlayingThis) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                onPlayStation(station, displayedStations)
                                            }
                                            .semantics {
                                                this.role = Role.Button
                                                this.contentDescription = "${station.name}. ${station.genre}, ${station.city}$playingBadge$favBadge. Canlı dinlemek için çift dokunun."
                                                this.customActions = listOf(
                                                    CustomAccessibilityAction("Canlı Radyoyu Başlat") {
                                                        onPlayStation(station, displayedStations)
                                                        true
                                                    },
                                                    CustomAccessibilityAction(if (isFav) "Favorilerden Çıkar" else "Favorilere Ekle") {
                                                        onToggleFavorite(station)
                                                        true
                                                    }
                                                )
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clearAndSetSemantics { }
                                        ) {
                                            Icon(
                                                imageVector = if (isPlayingThis) Icons.Default.GraphicEq else Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = station.name + (if (isPlayingThis) " (Çalıyor)" else ""),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${station.genre} • ${station.city}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = { onToggleFavorite(station) },
                                        modifier = Modifier.semantics {
                                            this.role = Role.Button
                                            this.contentDescription = "${station.name} radyosunu ${if (isFav) "favorilerden çıkar" else "favorilere ekle"}"
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                            contentDescription = null,
                                            tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AccessibleButton(
                    text = "Radyo Listesini Kapat",
                    contentDesc = "Radyo istasyonları penceresini kapat",
                    icon = Icons.Default.Close,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = onDismiss
                )
            }
        }
    }
}
